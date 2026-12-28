/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.maven.processors;

import com.codename1.maven.annotations.AbstractAnnotationProcessor;
import com.codename1.maven.annotations.AnnotatedClass;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;
import com.codename1.maven.annotations.ClassScanner;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.Type;

/**
 * Generates a router for every `@RestController`, and the `main` that serves them.
 *
 * The shape is Spring's on purpose -- `@RestController`, `@GetMapping`,
 * `@PathVariable`, `@RequestParam`, `@RequestBody`, `@ResponseStatus` mean here what
 * they mean there -- so that reading one is enough to read the other. What differs is
 * where the work happens: Spring resolves a route by walking a registry at request
 * time, and this resolves it at build time into code that compares the request's own
 * bytes.
 *
 * That is the reason to generate rather than reflect. A handwritten
 * `if ("/healthz".equals(request.getTarget()))` builds a String for the target,
 * hashes it and compares it, on every request and for every route it tests before the
 * one that matches; and it is wrong the moment the client appends a query string. The
 * generated form holds each route as a `byte[]` constant and asks the Request whether
 * its path bytes are those bytes -- no String, no hash, and the query cannot break it.
 * A route with no path variables therefore allocates nothing at all, which is what
 * keeps the collector out of the request path.
 *
 * Reflection is not an option regardless: this code is translated to C, and
 * `Class.forName` on an obfuscated name does not survive that. Generating source that
 * the same compiler sees is what makes the wiring visible to the dead-code pass.
 */
public final class RestControllerAnnotationProcessor extends AbstractAnnotationProcessor {

    private static final String PKG = "Lcom/codename1/backend/annotations/";
    private static final String MVC_CONTROLLER = PKG + "Controller;";

    private static boolean resolvesGraphQL(AnnotatedClass cls) {
        for (MethodInfo m : cls.getMethods()) {
            if (BackendGraphQL.isMapping(m)) {
                return true;
            }
        }
        return false;
    }
    private static final String MODEL_ATTRIBUTE = PKG + "ModelAttribute;";
    private static final String MVC = "com.codename1.backend.mvc.";
    private static final String CONTROLLER = PKG + "RestController;";
    private static final String REQUEST_MAPPING = PKG + "RequestMapping;";
    private static final String CROSS_ORIGIN = PKG + "CrossOrigin;";
    private static final String PATH_VARIABLE = PKG + "PathVariable;";
    private static final String REQUEST_PARAM = PKG + "RequestParam;";
    private static final String REQUEST_HEADER = PKG + "RequestHeader;";
    private static final String REQUEST_PART = PKG + "RequestPart;";
    private static final String AUTHENTICATION_PRINCIPAL = PKG + "AuthenticationPrincipal;";
    private static final String AUTHENTICATION_TYPE = "com.codename1.backend.security.Authentication";
    private static final String CSRF_TOKEN_TYPE = "com.codename1.backend.security.CsrfToken";
    private static final String SECURITY_SUPPORT = "com.codename1.impl.backend.security.SecuritySupport";
    private static final String REQUEST_BODY = PKG + "RequestBody;";
    private static final String RESPONSE_STATUS = PKG + "ResponseStatus;";
    private static final String WEBSOCKET_MAPPING = PKG + "WebSocketMapping;";
    private static final String REQUEST_BODY_LIMIT = PKG + "RequestBodyLimit;";
    private static final String WEBSOCKET_INTERFACE = "com/codename1/backend/WebSocket";
    static final String OPEN_TELEMETRY = PKG + "OpenTelemetry;";
    static final String VIRTUAL_THREAD_STACK = PKG + "VirtualThreadStack;";

    /// The application.properties key that enables tracing without touching the
    /// source, read at build time from the module directory -- where Config reads
    /// the same file at run time.
    static final String OTEL_ENABLED_PROPERTY = BackendSettings.TELEMETRY_KEY;

    /** Mapping annotation to the HTTP method it stands for. */
    private static final Map<String, String> MAPPINGS;
    static {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put(PKG + "GetMapping;", "GET");
        m.put(PKG + "PostMapping;", "POST");
        m.put(PKG + "PutMapping;", "PUT");
        m.put(PKG + "DeleteMapping;", "DELETE");
        m.put(PKG + "PatchMapping;", "PATCH");
        MAPPINGS = Collections.unmodifiableMap(m);
    }

    private static final String REQUEST_TYPE = "com.codename1.backend.HttpServer.Request";

    /**
     * The same class as the descriptor spells it, for the same reason as
     * RESPONSE_TYPE_BINARY below: a parameter's type comes from the descriptor,
     * where a member class is Outer$Inner, so comparing against the dotted
     * spelling alone never matched -- and a handler taking the Request itself,
     * which the refusal message names as the way out, was refused.
     */
    private static final String REQUEST_TYPE_BINARY = "com.codename1.backend.HttpServer$Request";

    /** Either spelling of HttpServer.Request. */
    private static boolean isRequestType(String javaType) {
        return REQUEST_TYPE.equals(javaType) || REQUEST_TYPE_BINARY.equals(javaType);
    }
    private static final String RESPONSE_TYPE = "com.codename1.backend.HttpServer.Response";

    /**
     * The same class as the DESCRIPTOR spells it. A nested class is
     * Outer$Inner in bytecode, and the type derived from the descriptor keeps
     * that -- so comparing against the dotted source spelling alone never
     * matched, and both places that ask "is this a Response" were dead code:
     * emitRoute never took the branch that SENDS one, and the encodable check
     * never exempted it. Returning a Response from a controller, which the
     * refusal message itself offers as the way to take control of the reply,
     * did not work.
     */
    private static final String RESPONSE_TYPE_BINARY =
            "com.codename1.backend.HttpServer$Response";

    /** Either spelling of HttpServer.Response. */
    private static boolean isResponseType(String javaType) {
        return RESPONSE_TYPE.equals(javaType) || RESPONSE_TYPE_BINARY.equals(javaType);
    }

    /**
     * The verbs HttpServer routes. It compares them with equals and answers 501
     * to everything else before dispatch, so this list is the whole truth about
     * what a generated route can be reached by. Kept in the same order the
     * server declares it.
     */
    /**
     * The JDK types Json.writeValue has a branch for, and therefore the only ones
     * a handler may return without writing itself. Kept in the order that method
     * tests them so the two can be read side by side: String; the integral boxes;
     * the floating ones; Map; List; byte[] (handled as an array before this);
     * Collection, of which Set is the shape people actually return.
     */
    private static final Set<String> JSON_JDK_TYPES = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList(
                    "java.lang.String", "java.lang.Character",
                    "java.lang.Boolean", "java.lang.Integer", "java.lang.Long",
                    "java.lang.Short", "java.lang.Byte",
                    "java.lang.Double", "java.lang.Float",
                    "java.util.Map", "java.util.HashMap", "java.util.LinkedHashMap",
                    "java.util.TreeMap", "java.util.SortedMap",
                    "java.util.List", "java.util.ArrayList", "java.util.LinkedList",
                    "java.util.Collection", "java.util.Set", "java.util.HashSet",
                    "java.util.LinkedHashSet", "java.util.TreeSet", "java.util.SortedSet")));

    private static final List<String> ROUTABLE_METHODS = Collections.unmodifiableList(
            Arrays.asList("GET", "POST", "HEAD", "PUT", "DELETE", "PATCH", "OPTIONS"));
    /// The marker for a @RequestMapping that names no verb.
    private static final String ANY_VERB = "*";
    /// What a verb-less mapping answers.
    private static final List<String> ANY_VERBS = Collections.unmodifiableList(
            Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH"));

    /** Where the generated bootstrap's name is left for the packaging goal to read. */
    public static final String MAIN_CLASS_RESOURCE = "META-INF/cn1-backend-main";
    /// The service file naming the generated JSON codec registry; see
    /// `com.codename1.impl.backend.JsonCodecDefault` in the JVM runtime.
    static final String CODEC_SERVICE_RESOURCE =
            "META-INF/services/com.codename1.impl.backend.JsonCodec$Registry";

    /**
     * Where the routers, websocket endpoints and routes the wiring was built from
     * are left for the test pass, which writes a wiring of its own per test
     * context and has to register the same handlers. One tab-separated record a
     * line: {@code package}, {@code router}, {@code socket} and {@code route}.
     */
    public static final String WIRING_RESOURCE = "META-INF/cn1-backend-wiring";

    private final TreeMap<String, Controller> controllers = new TreeMap<String, Controller>();
    /**
     * Path to the source name of the endpoint serving it, sorted so the generated
     * entry point is byte-identical across builds.
     */
    private final TreeMap<String, WebSocketEndpoint> webSockets =
            new TreeMap<String, WebSocketEndpoint>();

    /** One @WebSocketMapping class. */
    private static final class WebSocketEndpoint {
        String binaryName;
        String sourceName;
        String packageName;
        String path;
        /// @WebSocketMapping maxMessageBytes; 0 for the server's cap.
        long maxMessageBytes;
    }

    /**
     * Every route shape seen so far, across every controller, to the method that
     * claimed it. Kept beside `controllers` rather than inside one, because the
     * generated bootstrap chains the routers and returns the first non-null
     * response: two controllers colliding makes the later one unreachable in
     * exactly the way two methods in one controller do.
     */
    /// Whether the generated entry point registers server-side daos. Settled
    /// when the entry point is written; see [#hasGeneratedDaos].
    private boolean daos;
    /// The generated `CliApplication` of this module's `@Command` classes, or
    /// null; set by [CommandAnnotationProcessor], which runs first.
    private String cliApplication;
    /// The name the command-line help prints, or null.
    private String cliName;

    /// The beans this build resolved, once [#finish] has asked for them.
    BackendBeans beans;

    /// Whether the entry point installs the development MCP tools. True for the
    /// JVM build `cn1:backend` runs; the packaging goal turns it off unless asked.
    boolean devTools = true;

    /// See [#devTools].
    public void setDevTools(boolean devTools) {
        this.devTools = devTools;
    }

    /// Whether the generated entry point installs a tracer, and the service
    /// name it passes. Settled in [#finish], before any source is generated,
    /// because the routers name their routes for it too.
    boolean telemetry;
    String telemetryServiceName;

    /// The settings annotations, and whether the build asked for the management
    /// and MCP endpoints. Settled in [#finish] beside [#telemetry].
    BackendSettings settings;

    /// The C stack `@VirtualThreadStack` asks for, in bytes, or 0 when no class
    /// asks. Settled in [#finish] beside [#telemetry].
    int virtualThreadStack;

    private final Map<String, String> routeShapes = new LinkedHashMap<String, String>();

    /** Which controller claimed each shape, so a clash names the other one. */
    private final Map<String, String> routeOwners = new LinkedHashMap<String, String>();

    private static final class Controller {
        boolean mvc;
        String binaryName;
        /**
         * The name to WRITE, which is the binary one until the controller is a
         * member class: Notes$Api is how the class file names it and Notes.Api is
         * how Java source has to, and the generated bootstrap and router both
         * refer to the type by name.
         */
        String sourceName;
        String packageName;
        String simpleName;
        String routerSimpleName;
        List<String> basePaths = new ArrayList<String>();
        List<Route> routes = new ArrayList<Route>();
        /** The controller's own @ExceptionHandler methods, deepest type first. */
        List<BackendExceptionHandlers.Handler> handlers =
                new ArrayList<BackendExceptionHandlers.Handler>();
    }

    private static final class Route {
        String httpMethod;
        /// From a @RequestMapping that named no verb; a specific mapping wins over it.
        boolean anyVerb;
        String pattern;
        String javaMethod;
        String returnJavaType;
        boolean view;
        int status;
        /// What a null result answers: 404, or [#status] under cn1.web.springEmptyResponses.
        int nullStatus = 404;
        List<Param> params = new ArrayList<Param>();
        /** The literal bytes before the first `{`; the whole pattern when there is none. */
        String prefix;
        /** For each variable, the literal that must follow it; "" when it runs to the end. */
        List<String> after = new ArrayList<String>();
        /// The last variable takes the rest of the path, slashes included:
        /// `{name:.+}`, `{name:.*}` or Spring's `{*name}`.
        boolean greedyLast;
        /// `{name:.*}` and `{*name}`: the catch-all may also be empty.
        boolean emptyLast;
        /// Spring's trailing `/**`: the remainder is empty or starts at a `/`, so
        /// `/w/**` takes `/w`, `/w/` and `/w/x/y` but never `/wx`.
        boolean slashed;
        /// @RequestBodyLimit of the method, else of its class; -1 for none.
        long bodyLimit = -1;
        /// A Kotlin handler called through its `$default` twin: the generated
        /// class (internal name) holding the static method that calls it.
        String kotlinBridge;
        /// A Kotlin `suspend` handler: its last parameter is the continuation,
        /// and the router waits for the coroutine's result.
        boolean suspend;
        /// A handler returning a Kotlin `Flow`: collected into a list, answered
        /// as a JSON array.
        boolean flow;
        /**
         * The statements that write `result` through the generated codecs, when the
         * return type is one of the application's own classes or holds one; null
         * when Json writes it as it is.
         */
        String codecWrite;
        /** Whether any parameter is checked before the call. */
        boolean validates;
        /** The media types the route consumes, comma separated, or null for any. */
        String consumes;
        /** The media types the route produces, comma separated, or null for any. */
        String produces;
        /** The expression building the route's @CrossOrigin policy, or null. */
        String cors;
        /// Method security (`@PreAuthorize`, `@Secured`, `@RolesAllowed`) applies,
        /// for the OpenAPI document.
        boolean secured;
    }

    private static final class Param {
        String kind;      // PATH, QUERY, HEADER, BODY, PART, REQUEST, AUTHENTICATION, PRINCIPAL, CSRF
        String name;
        String javaType;
        /** The same type with its arguments, when the method carried a signature. */
        String genericJavaType;
        String defaultValue;
        /**
         * Whether the annotation names a defaultValue at all. The attribute's own default
         * is "", so only the class file can tell {@code defaultValue = ""} (written, and
         * in Spring a parameter that may be omitted and binds "") from no default.
         */
        boolean explicitDefault;
        /** From the annotation. A request missing a required binding is refused. */
        boolean required;
        /** Set when the body is decoded into a local before the call. */
        String local;
        int variableIndex = -1;
        /**
         * The statements that read `parsed` into `target` through the generated
         * codecs, when the body is one of the application's own classes or holds
         * one; null when the body binds as parsed.
         */
        String codecRead;
        /// Reads the body's bytes straight into the class, or null when its
        /// type is read from the parsed tree.
        String codecStream;
        String formBinding;
        /**
         * The checks of the parameter's constraints, against the local
         * cn1Arg{index}, reporting into cn1Violations; null when it has none.
         */
        String validation;
        /// The parameter's annotations, for the constraints in the OpenAPI document.
        Map<String, AnnotationValues> annotations;
        /// A Kotlin parameter with a default: its bit in the mask of the
        /// handler's `$default` twin, set when the request leaves it out; -1.
        int kotlinBit = -1;
    }

    /// The generated helper that runs a Kotlin coroutine to its result.
    static final String KOTLIN_SUSPEND = "com.codename1.generated.backend.KotlinCoroutines";

    /// Kotlin handlers called through their `$default` twins: per generated
    /// bridge class (internal name), the twins it calls.
    private final Map<String, String> kotlinBridgeOwners = new HashMap<String, String>();
    private final Map<String, Map<String, MethodInfo>> kotlinBridges =
            new LinkedHashMap<String, Map<String, MethodInfo>>();

    /// The handler call through the route's bridge, with a mask that has the bit
    /// of every defaulted parameter the request left out.
    private static String kotlinDefaultsCall(Route route, String args) {
        StringBuilder mask = new StringBuilder();
        for (Param p : route.params) {
            if (p.kotlinBit < 0) {
                continue;
            }
            String present = kotlinPresent(p);
            if (mask.length() > 0) {
                mask.append(" | ");
            }
            mask.append("(").append(present).append(" ? 0 : ").append(1 << p.kotlinBit).append(")");
        }
        String bridge = route.kotlinBridge.replace('/', '.');
        return bridge + "." + route.javaMethod + "(impl" + (args.length() > 0 ? ", " + args : "")
                + ", " + mask + ")";
    }

    /// Writes the bridge classes into the output directory, which is on the
    /// classpath the routers compile against.
    private void writeKotlinBridges(ProcessorContext ctx) {
        for (Map.Entry<String, Map<String, MethodInfo>> e : kotlinBridges.entrySet()) {
            String bridge = e.getKey();
            String owner = kotlinBridgeOwners.get(bridge);
            File file = new File(ctx.getOutputClassDir(), bridge + ".class");
            if (KotlinClasses.isForeignClass(file)) {
                ctx.error("The application declares " + bridge.replace('/', '.') + ", the name the "
                        + "build gives the Kotlin defaults bridge of " + owner.replace('/', '.')
                        + "; rename that class");
                continue;
            }
            try {
                java.nio.file.Files.createDirectories(file.getParentFile().toPath());
                java.nio.file.Files.write(file.toPath(),
                        KotlinClasses.methodBridge(bridge, owner, e.getValue().values()));
            } catch (IOException ex) {
                ctx.error("Could not write " + file + ": " + ex.getMessage());
            }
        }
    }

    /// The @ControllerAdvice classes: binary name to the resolver source.
    private final Map<String, String> adviceSources = new LinkedHashMap<String, String>();
    /// {AnnotatedClass, handlers, advice} of advice selecting controllers by type
    /// or annotation, generated once every controller has been seen.
    private final List<Object[]> pendingAdvice = new ArrayList<Object[]>();
    private final List<AnnotatedClass> controllerClasses = new ArrayList<AnnotatedClass>();

    /// The validation checks, created with the first constrained parameter.
    private BackendValidation validation;

    private BackendValidation validation(ProcessorContext ctx) {
        if (validation == null) {
            validation = new BackendValidation(ctx);
        }
        return validation;
    }

    /// {AnnotatedClass, description} of every handler parameter the security
    /// layer fills in, for the check that the module has a chain at all.
    private final List<Object[]> securityParameters = new ArrayList<Object[]>();

    /// The JSON codecs for the application's own classes, created with the first
    /// route that needs one.
    private BackendJsonCodecs codecs;

    private BackendJsonCodecs codecs(ProcessorContext ctx) {
        if (codecs == null) {
            codecs = BackendJsonCodecs.of(ctx);
        }
        return codecs;
    }

    @Override
    public Set<String> getAnnotationDescriptors() {
        Set<String> out = new java.util.LinkedHashSet<String>();
        out.add(CONTROLLER);
        out.add(MVC_CONTROLLER);
        out.add(WEBSOCKET_MAPPING);
        // A module whose only endpoints are gRPC services still needs the wiring.
        out.add(BackendGrpc.GRPC_SERVICE);
        out.add(BackendExceptionHandlers.CONTROLLER_ADVICE);
        out.add(BackendExceptionHandlers.REST_CONTROLLER_ADVICE);
        return out;
    }

    @Override
    public void processClass(AnnotatedClass cls, ProcessorContext ctx) throws ProcessingException {
        if (cls.getClassAnnotation(WEBSOCKET_MAPPING) != null) {
            processWebSocket(cls, ctx);
            // Falls through on purpose: nothing stops one class being both a
            // controller and a websocket endpoint, and refusing that would be an
            // arbitrary rule rather than a real constraint.
        }
        AnnotationValues advice = BackendExceptionHandlers.advice(cls);
        if (advice != null && BuildHintAnnotationProcessor.hasBackingSource(cls,
                ctx.getCompileSourceRoots(), ctx.getSourceEncoding())) {
            List<BackendExceptionHandlers.Handler> handlers =
                    BackendExceptionHandlers.collect(ctx, cls);
            if (handlers == null) {
                return;
            }
            if (BackendExceptionHandlers.selectsByType(advice)) {
                // Needs every controller; written in finish().
                pendingAdvice.add(new Object[] {cls, handlers, advice});
            } else {
                adviceSources.put(BackendExceptionHandlers.adapterName(cls.getBinaryName()),
                        BackendExceptionHandlers.adapter(cls, handlers, advice));
            }
        }
        if (cls.getClassAnnotation(CONTROLLER) == null && cls.getClassAnnotation(MVC_CONTROLLER) == null) {
            return;
        }
        controllerClasses.add(cls);
        // A CLASS WHOSE SOURCE IS GONE is not a controller any more. Maven leaves
        // the old .class in target/classes when a source file is deleted or moved
        // and the module is rebuilt without clean, so a controller that no longer
        // exists went on generating its router and the cn1-backend-main marker --
        // and its endpoints went on being packaged and served, which is the one
        // outcome nobody would look for after deleting the file.
        //
        // Answered conservatively by the check BuildHintAnnotationProcessor
        // already uses for the same problem: only a class it can positively show
        // has no source is skipped, so a live one is never dropped.
        if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                ctx.getSourceEncoding())) {
            return;
        }
        if (cls.isInterface() || cls.isAbstract()) {
            ctx.error(cls, "@RestController must be a concrete class: " + cls.getBinaryName());
            return;
        }
        if (cls.getClassAnnotation(CONTROLLER) != null && cls.getClassAnnotation(MVC_CONTROLLER) != null) {
            ctx.error(cls, "Choose @Controller or @RestController, not both");
            return;
        }
        Controller controller = new Controller();
        controller.mvc = cls.getClassAnnotation(MVC_CONTROLLER) != null;
        controller.binaryName = cls.getBinaryName();
        controller.sourceName = cls.getSourceName();
        controller.packageName = RestClientAnnotationProcessor.packageOf(controller.binaryName);
        controller.simpleName = RestClientAnnotationProcessor.simpleName(controller.binaryName);
        controller.routerSimpleName = controller.simpleName + "Router";
        controller.basePaths.addAll(pathsOf(inheritedClassMapping(ctx, cls)));
        if (controller.basePaths.isEmpty()) {
            controller.basePaths.add("");
        }
        // What the constructor is given is the bean pass's to decide -- see
        // BackendBeans -- like every other bean's.

        for (MethodInfo m : mappedMethods(ctx, cls)) {
            if (m.isConstructor() || m.isSynthetic() || m.isStatic() || !m.isPublic()) {
                continue;
            }
            String httpMethod = null;
            List<String> paths = null;
            AnnotationValues used = null;
            for (Map.Entry<String, String> e : MAPPINGS.entrySet()) {
                AnnotationValues values = m.getAnnotation(e.getKey());
                if (values != null) {
                    if (httpMethod != null) {
                        ctx.error(cls, "More than one mapping annotation on "
                                + controller.binaryName + "." + m.getName());
                        return;
                    }
                    httpMethod = e.getValue();
                    paths = pathsOf(values);
                    used = values;
                }
            }
            AnnotationValues mapping = m.getAnnotation(REQUEST_MAPPING);
            if (mapping != null) {
                if (httpMethod != null) {
                    ctx.error(cls, "@RequestMapping and a shorthand mapping on the same "
                            + "method: " + controller.binaryName + "." + m.getName());
                    return;
                }
                // No verb answers every one, as in Spring: GET (and so HEAD), POST,
                // PUT, DELETE and PATCH. OPTIONS stays with the server's own answer,
                // as Spring keeps it for its default OPTIONS handling.
                httpMethod = mapping.getStringOrDefault("method", "");
                if (httpMethod.isEmpty()) {
                    httpMethod = ANY_VERB;
                }
                paths = pathsOf(mapping);
                used = mapping;
            }
            if (httpMethod == null) {
                continue;
            }
            // The verb is emitted into the router verbatim, and HttpServer
            // answers 501 to anything outside this set BEFORE dispatch -- so a
            // mistyped or unsupported one compiles into a branch no request can
            // ever reach, and both the build and the running server report
            // success while the endpoint simply does not exist. Case matters
            // for the same reason: the server compares with equals, so "get"
            // is not "GET".
            if (!ANY_VERB.equals(httpMethod) && !ROUTABLE_METHODS.contains(httpMethod)) {
                ctx.error(cls, controller.binaryName + "." + m.getName() + " maps HTTP "
                        + "method \"" + httpMethod + "\", which the server does not route: "
                        + "the request would be answered 501 before reaching it. Use one of "
                        + ROUTABLE_METHODS + ", in upper case.");
                return;
            }
            if (paths.isEmpty()) {
                paths = Collections.singletonList("");
            }
            List<String> verbs = ANY_VERB.equals(httpMethod) ? ANY_VERBS
                    : Collections.singletonList(httpMethod);
            for (String verb : verbs)
            for (String base : controller.basePaths) {
                for (String path : paths) {
                    Route route = buildRoute(cls, m, verb, join(base, path), ctx);
                    if (route == null) {
                        return;
                    }
                    route.anyVerb = ANY_VERB.equals(httpMethod);
                    // A method's own consumes/produces win; the class's apply to
                    // a method that names none, as in Spring.
                    AnnotationValues classMapping = cls.getClassAnnotation(REQUEST_MAPPING);
                    route.consumes = mediaTypes(used, classMapping, "consumes");
                    route.produces = mediaTypes(used, classMapping, "produces");
                    AnnotationValues crossOrigin = m.getAnnotation(CROSS_ORIGIN);
                    route.cors = crossOriginPolicy(crossOrigin != null ? crossOrigin
                            : cls.getClassAnnotation(CROSS_ORIGIN), route.httpMethod);
                    controller.routes.add(route);
                }
            }
        }
        if (controller.routes.isEmpty() && controller.mvc && resolvesGraphQL(cls)) {
            // A @Controller of GraphQL resolvers only, as Spring for GraphQL
            // has them: BackendGraphQL wires it, and it serves no route.
            return;
        }
        if (controller.routes.isEmpty()) {
            ctx.error(cls, "@RestController declares no mapped methods: " + controller.binaryName);
            return;
        }
        if (!routeShapesAreDistinct(cls, controller, ctx)) {
            return;
        }
        List<BackendExceptionHandlers.Handler> handlers = BackendExceptionHandlers.collect(ctx, cls);
        if (handlers == null) {
            return;
        }
        controller.handlers.addAll(handlers);
        controllers.put(controller.binaryName, controller);
    }

    /**
     * Refuses two routes in one controller that no request can tell apart.
     *
     * A variable's NAME is not part of what the matcher sees, so `GET /notes/{id}`
     * and `GET /notes/{name}` are one shape. The generated router tests the
     * branches in order and returns from the first, which left the second method
     * permanently unreachable with nothing at build time or run time saying so.
     *
     * The shapes are held across controllers, not just within one: the bootstrap
     * chains the routers and takes the first non-null response, so a collision
     * between two controllers is unreachable in precisely the same way.
     */
    private boolean routeShapesAreDistinct(AnnotatedClass cls, Controller controller,
            ProcessorContext ctx) {
        // A verb-specific mapping wins over a verb-less one on the same path, as in
        // Spring: the verb-less method's route for that verb is dropped, so the
        // specific one is checked first.
        List<Route> ordered = new ArrayList<Route>();
        for (Route route : controller.routes) {
            if (!route.anyVerb) {
                ordered.add(route);
            }
        }
        for (Route route : controller.routes) {
            if (route.anyVerb) {
                ordered.add(route);
            }
        }
        for (int i = 0; i < ordered.size(); i++) {
            Route route = ordered.get(i);
            String shape = route.httpMethod + " " + route.pattern.replaceAll("\\{[^}]*\\}", "{}");
            String first = routeShapes.get(shape);
            if (first != null && route.anyVerb) {
                controller.routes.remove(route);
                continue;
            }
            if (first != null) {
                ctx.error(cls, controller.binaryName + "." + route.javaMethod + " and " + first
                        + " both answer " + shape + ". A path variable's NAME is not part of "
                        + "what a request carries, so nothing can tell them apart; the routers "
                        + "are tried in order and the second can never run. Give them different "
                        + "paths, or one method.");
                return false;
            }
            // Within one controller a literal route is emitted before any variable
            // route that would swallow it -- see the comparator in generateRouter.
            // ACROSS controllers nothing orders them: the bootstrap tries the
            // routers in turn and takes the first non-null, so a variable route in
            // an alphabetically earlier controller answers a literal route's own
            // path and that method never runs. There is no ordering to fix, since
            // a router is a set of routes rather than a single pattern, so the
            // ambiguity is reported instead of being resolved arbitrarily.
            String clash = crossControllerClash(controller, route, shape);
            if (clash != null) {
                ctx.error(cls, clash);
                return false;
            }
            routeShapes.put(shape, controller.binaryName + "." + route.javaMethod);
            routeOwners.put(shape, controller.binaryName);
        }
        return true;
    }

    /**
     * Whether a route from another controller and this one can answer each other's
     * paths, and the message saying so.
     *
     * Only ACROSS controllers: inside one, generateRouter's comparator already
     * emits the literal route first.
     */
    private String crossControllerClash(Controller controller, Route route, String shape) {
        String mine = controller.binaryName;
        for (Map.Entry<String, String> e : routeOwners.entrySet()) {
            // Same controller included. Skipping it assumed generateRouter's
            // literal-first comparator settled everything inside one class, and it
            // does not: two DYNAMIC patterns have no dominance, so "/a/{x}/c" and
            // "/a/b/{y}" both answer /a/b/c and whichever the sort happens to emit
            // first wins. That is the same ambiguity as across controllers, and it
            // has the same answer.
            String other = e.getKey();
            // Same verb, or they cannot collide at all -- except that a generated
            // GET block also answers HEAD, so a GET route and a HEAD route on
            // overlapping paths DO compete even though the verbs differ.
            int mySpace = shape.indexOf(' ');
            int otherSpace = other.indexOf(' ');
            if (mySpace < 0 || otherSpace < 0) {
                continue;
            }
            String myVerb = shape.substring(0, mySpace);
            String otherVerb = other.substring(0, otherSpace);
            boolean sameVerb = myVerb.equals(otherVerb);
            boolean getAndHead = isGetHeadPair(myVerb, otherVerb);
            if (!sameVerb && !getAndHead) {
                continue;
            }
            if (!overlaps(other.substring(otherSpace + 1), shape.substring(mySpace + 1))) {
                continue;
            }
            // Inside ONE controller, a wholly literal route and a dynamic one are
            // resolved by generateRouter's comparator: it emits every route with
            // no variables before every route with any, so /users/me is matched
            // before /users/{id} and /users/42 still falls through to it. That
            // pair is the single most ordinary thing to write, and it is what the
            // message below tells people to do -- refusing it left no way to
            // write it at all.
            // Only that pair. Two DYNAMIC shapes have no dominance in that
            // comparator, so "/a/{x}/c" against "/a/b/{y}" is still ambiguous,
            // and two literals that overlap are the same literal twice.
            // Within ONE controller a GET and a HEAD are ordered rather than
            // ambiguous: generateRouter's comparator emits HEAD's own block ahead
            // of GET's fallback, so the declared HEAD wins and the GET still
            // answers everything else. Across controllers there is no such order
            // -- the routers are tried in whatever sequence the bootstrap lists
            // them -- so that pair is exactly as ambiguous as two GETs.
            if (getAndHead && !sameVerb && mine.equals(e.getValue())) {
                continue;
            }
            if (mine.equals(e.getValue()) && isLiteralShape(other) != isLiteralShape(shape)) {
                continue;
            }
            return mine + "." + route.javaMethod + " answers " + shape + ", which "
                    + e.getValue() + " also answers as " + other + ". The routers are "
                    + "tried one after another, so whichever controller happens to "
                    + "come first takes the request and the other method never runs. "
                    + "Put both routes in one controller, where the more specific one "
                    + "is matched first, or give them different paths.";
        }
        return null;
    }

    /**
     * The class for an internal name as it appears on the COMPILE CLASSPATH,
     * whether that is a directory of classes or a jar, or null when it is on
     * neither. Read with ASM rather than loaded: a build must not run a
     * dependency's static initialisers to answer a question about its shape.
     */
    private static AnnotatedClass fromCompileClasspath(ProcessorContext ctx, String internalName) {
        String entryName = internalName + ".class";
        for (String element : ctx.getCompileClasspath()) {
            File file = new File(element);
            if (file.isDirectory()) {
                File candidate = new File(file, entryName.replace('/', File.separatorChar));
                if (candidate.isFile()) {
                    try {
                        return ClassScanner.readClass(candidate);
                    } catch (Exception err) {
                        return null;
                    }
                }
                continue;
            }
            if (!file.isFile()) {
                continue;
            }
            try {
                ZipFile zip = new ZipFile(file);
                try {
                    ZipEntry entry = zip.getEntry(entryName);
                    if (entry != null) {
                        InputStream in = zip.getInputStream(entry);
                        try {
                            return ClassScanner.readClass(in, file);
                        } finally {
                            in.close();
                        }
                    }
                } finally {
                    zip.close();
                }
            } catch (Exception err) {
                continue;             // an unreadable entry is not an answer
            }
        }
        return null;
    }

    /**
     * Whether these two verbs are the GET/HEAD pair, in either order.
     *
     * They are not the same verb, but they answer the same requests: a generated
     * GET block accepts HEAD, which is what makes a controller with only
     * @GetMapping usable by a health check.
     */
    private static boolean isGetHeadPair(String a, String b) {
        return ("GET".equals(a) && "HEAD".equals(b)) || ("HEAD".equals(a) && "GET".equals(b));
    }

    /** The descriptor the scanner keys @Generated by. */
    private static final String GENERATED = PKG + "Generated;";

    /**
     * Whether a class of this name exists AND is somebody else's.
     *
     * The name being taken is not enough. An incremental build -- process-classes
     * a second time, without a clean -- scans target/classes and finds the router
     * this processor wrote on the FIRST pass, so an unconditional lookup reported
     * the processor's own output as a class it would overwrite. Every project
     * using @RestController failed its second build, and only a clean fixed it.
     * Generated classes carry the marker for exactly this reason; a real
     * user-defined collision has no marker and is still refused.
     */
    private static boolean isNotOurOwnOutput(ProcessorContext ctx, String binaryName) {
        AnnotatedClass existing = ctx.lookup(binaryName.replace('.', '/'));
        return existing != null && !existing.getClassAnnotations().containsKey(GENERATED);
    }

    /** HEAD sorts ahead of everything, so its own block precedes GET's fallback. */
    private static int methodRank(String httpMethod) {
        return "HEAD".equals(httpMethod) ? 0 : 1;
    }

    /** A shape with no variables at all, which the router matches before any. */
    private static boolean isLiteralShape(String shape) {
        return shape.indexOf('{') < 0;
    }

    /**
     * Whether one path can satisfy both shapes.
     *
     * Two patterns that BOTH hold variables can still collide: "/a/{x}/c" and
     * "/a/b/{y}" are different shapes, and "/a/b/c" is answered by either. An
     * earlier version compared a variable pattern only against a literal one and
     * returned early whenever both had a variable, which is exactly the case this
     * misses. Segment by segment instead: a variable segment matches any single
     * segment, so two shapes overlap when they have the same number of segments
     * and every pair of segments is compatible.
     */
    private static boolean overlaps(String left, String right) {
        String[] a = left.split("/", -1);
        String[] b = right.split("/", -1);
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (!segmentsOverlap(a[i], b[i])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether two single segments can be the same text.
     *
     * A segment is a literal, a whole variable, or a variable with literal text
     * around it ("{}.json"). Two segments that both contain a variable overlap
     * only when their fixed edges permit it; anything less certain errs toward
     * reporting an ambiguity rather than shipping one.
     */
    static boolean segmentsOverlap(String left, String right) {
        boolean leftVar = left.indexOf("{}") >= 0;
        boolean rightVar = right.indexOf("{}") >= 0;
        if (!leftVar && !rightVar) {
            return left.equals(right);
        }
        if (leftVar && rightVar) {
            // The fixed EDGES decide it. Both carry a variable, but "{}.json" and
            // "{}.xml" cannot both match one segment, and returning true here
            // refused a controller that could never be ambiguous -- while the
            // matcher this check guards handles literals around a variable
            // perfectly well. A segment matching both must start with both
            // prefixes and end with both suffixes, which is only possible when one
            // of each pair contains the other.
            String leftPrefix = left.substring(0, left.indexOf("{}"));
            String rightPrefix = right.substring(0, right.indexOf("{}"));
            String leftSuffix = left.substring(left.lastIndexOf("{}") + 2);
            String rightSuffix = right.substring(right.lastIndexOf("{}") + 2);
            boolean prefixesAgree = leftPrefix.startsWith(rightPrefix)
                    || rightPrefix.startsWith(leftPrefix);
            boolean suffixesAgree = leftSuffix.endsWith(rightSuffix)
                    || rightSuffix.endsWith(leftSuffix);
            return prefixesAgree && suffixesAgree;
        }
        String pattern = leftVar ? left : right;
        String literal = leftVar ? right : left;
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.startsWith("{}", i)) {
                regex.append("[^/]+");
                i++;
            } else {
                char c = pattern.charAt(i);
                if ("\\.[]{}()*+-?^$|".indexOf(c) >= 0) {
                    regex.append('\\');
                }
                regex.append(c);
            }
        }
        return literal.matches(regex.toString());
    }

    /// Compiles the constraints on one parameter into [Param#validation].
    ///
    /// The value is checked AFTER it is bound and BEFORE the method runs, so a
    /// request breaking a constraint has no side effect: the controller never
    /// sees it. Paths are stable -- the JSON property under the body, the
    /// annotation's name for a scalar parameter.
    private boolean prepareValidation(AnnotatedClass cls, MethodInfo m, Param p,
            Map<String, AnnotationValues> annotations, String genericType, int index,
            Route route, ProcessorContext ctx) {
        if (!BackendValidation.constrained(annotations)) {
            return true;
        }
        String where = "parameter " + (index + 1) + " of " + cls.getBinaryName() + "."
                + m.getName();
        boolean root = "BODY".equals(p.kind) || "FORM".equals(p.kind);
        if (!root && !"PATH".equals(p.kind) && !"QUERY".equals(p.kind)
                && !"HEADER".equals(p.kind)) {
            ctx.error(cls, "Validation constraints apply to a @RequestBody, @ModelAttribute, "
                    + "@PathVariable, @RequestParam or @RequestHeader parameter, and " + where
                    + " is none of those");
            return false;
        }
        String type = p.genericJavaType != null ? p.genericJavaType
                : genericType != null ? genericType : p.javaType;
        String path = root ? "" : p.name == null || p.name.length() == 0 ? "arg" + index : p.name;
        try {
            p.validation = validation(ctx).check(annotations, type, "cn1Arg" + index,
                    quote(path), "cn1Violations", "", where);
        } catch (IllegalArgumentException err) {
            ctx.error(cls, err.getMessage());
            return false;
        }
        route.validates = true;
        return true;
    }

    /**
     * Splits a route pattern into the parts the generated matcher needs.
     *
     * `/notes/{id}/tags` becomes prefix `/notes/` and one variable followed by
     * `/tags`. The prefix is what the byte compare rejects on, which is most
     * requests for most routes, and it is why the split happens here rather than at
     * request time.
     */
    private Route buildRoute(AnnotatedClass cls, MethodInfo m, String httpMethod, String pattern,
            ProcessorContext ctx) {
        Route route = new Route();
        route.httpMethod = httpMethod;
        // CANONICALISED HERE, once, so the prefix, the matcher bytes and the
        // route shape below are all derived from what the server will compare
        // against. See RestClientAnnotationProcessor.canonicalPath.
        String declared = RestClientAnnotationProcessor.canonicalPath(pattern);
        route.pattern = declared.length() == 0 ? "/" : declared;
        route.javaMethod = m.getName();
        for (String guard : new String[] {BackendBeans.PRE_AUTHORIZE, BackendBeans.SECURED,
                BackendBeans.ROLES_ALLOWED}) {
            route.secured |= m.getAnnotation(guard) != null
                    || cls.getClassAnnotation(guard) != null;
        }

        // THE WHOLE PATTERN, not the part that becomes matcher bytes. A route's
        // prefix goes through byteArrayLiteral, which refuses a non-ASCII
        // character -- but for a dynamic route the prefix stops at the first '{',
        // and everything after it is emitted as an ordinary Java string that
        // bindPath compares against request.pathFrom(). That comparison is against
        // widened wire octets, so "/files/{id}/caf\u00e9" matched neither the raw
        // UTF-8 spelling nor the percent-encoded one: the route packaged cleanly
        // and answered 404 to every request, which is the failure a build-time
        // check exists to prevent. The contract generator refuses the same thing
        // in the same words; this is the half that was only refused as far as the
        // first placeholder.
        int nonAscii = firstNonAscii(route.pattern);
        if (nonAscii >= 0) {
            ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " declares the "
                    + "route " + route.pattern + ", which holds a non-ASCII "
                    + "character at index " + nonAscii + ". A request target arrives "
                    + "as bytes, so such a route matches neither the raw spelling "
                    + "nor the percent-encoded one; percent-encode it in the "
                    + "annotation");
            return null;
        }

        // Spring's `/**` at the end: any number of segments, none included. An
        // anonymous catch-all from the slash on, which the matcher bounds at a
        // segment. Any other `*` outside a variable used to be matched as the
        // literal character -- a route that compiles and never answers -- so it
        // is refused where it is written.
        if (route.pattern.endsWith("/**")) {
            route.pattern = route.pattern.substring(0, route.pattern.length() - 3) + "{*cn1Rest}";
            route.slashed = true;
        }
        int depth = 0;
        for (int c = 0; c < route.pattern.length(); c++) {
            char ch = route.pattern.charAt(c);
            depth += ch == '{' ? 1 : ch == '}' ? -1 : 0;
            if (ch == '*' && depth == 0) {
                ctx.error(cls, "The route " + route.pattern + " on " + cls.getBinaryName() + "."
                        + m.getName() + " uses '*' outside a variable. Only a trailing /** "
                        + "(any remaining segments) or a {*name} catch-all is supported; name "
                        + "single segments as {variable}s");
                return null;
            }
        }
        int firstVar = route.pattern.indexOf('{');
        route.prefix = firstVar < 0 ? route.pattern : route.pattern.substring(0, firstVar);
        List<String> variableNames = new ArrayList<String>();
        int pos = firstVar;
        while (pos >= 0) {
            int close = route.pattern.indexOf('}', pos);
            if (close < 0) {
                ctx.error(cls, "Unclosed '{' in route " + route.pattern + " on "
                        + cls.getBinaryName() + "." + m.getName());
                return null;
            }
            String variableName = route.pattern.substring(pos + 1, close);
            int next = route.pattern.indexOf('{', close);
            // A PATTERN IN A VARIABLE, read as Spring 6's PathPattern reads it.
            // A {name:regex} variable matches within ONE segment, wherever it
            // sits: /files/{path:.+} answers /files/c.txt and is a 404 for
            // /files/a/b/c.txt. Only {*name} (and a trailing /**) spans
            // segments, and it must be last. In Spring 6, which has no suffix
            // matching, .+ adds nothing to a plain {name} (a value is never
            // empty and may hold dots), so it is matched as one. .* differs only
            // in also taking an empty last segment. Any other regex is refused
            // rather than ignored. The device's class library has no regex engine
            // the generated router could call, and a variable whose constraint
            // was silently dropped would answer requests the author meant to
            // reject; check such a format in the handler instead.
            String constraint = null;
            boolean spanning = false;
            if (variableName.startsWith("*")) {
                variableName = variableName.substring(1);
                spanning = true;
            } else if (variableName.indexOf(':') >= 0) {
                constraint = variableName.substring(variableName.indexOf(':') + 1);
                variableName = variableName.substring(0, variableName.indexOf(':'));
            }
            boolean last = next < 0 && close == route.pattern.length() - 1;
            if (spanning || constraint != null) {
                boolean oneSegment = ".+".equals(constraint)
                        || (".*".equals(constraint) && last);
                if (spanning ? !last : !oneSegment) {
                    ctx.error(cls, "The route " + route.pattern + " on "
                            + cls.getBinaryName() + "." + m.getName() + " "
                            + (spanning ? "has the catch-all {*" + variableName + "} before its end"
                               : "constrains {" + variableName + "} with " + constraint)
                            + ". Supported: {name:.+} in any segment, {name:.*} as the last "
                            + "segment, and {*name} or /** to take the remaining segments; "
                            + "check any other format in the method");
                    return null;
                }
                if (spanning) {
                    route.greedyLast = true;
                    route.emptyLast = true;
                    // Spring's {*name} owns the '/' in front of it: /raw/{*rest}
                    // binds "/a/b" for /raw/a/b, and "" for /raw itself. The slash
                    // moves into the variable, and the matcher holds the value to
                    // a segment boundary (/rawx is not a match).
                    if (pos > 0 && route.pattern.charAt(pos - 1) == '/') {
                        route.pattern = route.pattern.substring(0, pos - 1)
                                + route.pattern.substring(pos);
                        pos--;
                        close--;
                        route.slashed = true;
                        if (pos <= firstVar) {
                            route.prefix = route.pattern.substring(0, pos);
                        }
                    }
                } else if (last) {
                    route.emptyLast = ".*".equals(constraint);
                }
                // Spelled as a plain variable from here on, so the overlap check,
                // the contract and the trace all read one form.
                route.pattern = route.pattern.substring(0, pos) + "{" + variableName + "}"
                        + route.pattern.substring(close + 1);
                close = pos + variableName.length() + 1;
                next = route.pattern.indexOf('{', close);
            }
            // A NAME ONCE. Every binding is resolved with indexOf, which answers
            // the FIRST match, so /pairs/{id}/{id} bound both @PathVariable("id")
            // parameters to the first segment and dropped the second without a
            // word: the route matches, the handler runs, and one of its arguments
            // is the wrong one. Refused here rather than guessed at.
            if (variableNames.contains(variableName)) {
                ctx.error(cls, "The route " + route.pattern + " uses {"
                        + variableName + "} more than once, and every binding of it "
                        + "would get the first segment: " + cls.getBinaryName() + "."
                        + m.getName());
                return null;
            }
            variableNames.add(variableName);
            String following = next < 0 ? route.pattern.substring(close + 1)
                                        : route.pattern.substring(close + 1, next);
            // Two variables with nothing between them cannot be split. There is
            // no text to look for, so the matcher gives the first one everything
            // that is left and then fails because a second is still owed --
            // meaning the route compiles and then answers 404 to every request,
            // which is the worst way to be wrong. Nothing can bind it, so it is
            // refused where it is written.
            if (following.length() == 0 && next >= 0) {
                ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " declares the "
                        + "route " + route.pattern + ", where two variables are adjacent. "
                        + "Nothing separates them, so no request could ever match it. Put a "
                        + "literal between them, such as a '/' or a '-'.");
                return null;
            }
            route.after.add(following);
            pos = next;
        }

        Type[] paramTypes = Type.getArgumentTypes(m.getDescriptor());
        String[] genericParams = RestClientAnnotationProcessor.parseGenericParameterSignatures(
                m.getSignature(), paramTypes.length);
        List<Map<String, AnnotationValues>> paramAnnotations = m.getParameterAnnotations();
        Set<String> formNames = new LinkedHashSet<String>();
        // Kotlin, as Spring reads it: a binding names its value by the parameter's
        // name when the annotation does not, a nullable parameter or one with a
        // default is optional, and a default fills in for an absent value.
        // An inherited handler is read from the class that DECLARES it: its
        // names, its nullability and its $default twin live there, and the
        // bridge calls that class's static twin with this controller as receiver.
        final AnnotatedClass declaring = kotlinDeclaring(ctx, cls, m);
        boolean kotlin = KotlinClasses.isKotlin(declaring);
        List<String> kotlinNames = kotlin ? KotlinClasses.parameterNames(declaring, m) : null;
        MethodInfo kotlinDefaults = kotlin ? KotlinClasses.defaultsMethod(declaring, m) : null;
        Set<Integer> kotlinDefaulted = KotlinClasses.defaultPositions(declaring, kotlinDefaults,
                paramTypes.length);
        route.suspend = kotlin && KotlinClasses.isSuspend(m);
        int bound = paramTypes.length - (route.suspend ? 1 : 0);
        for (int i = 0; i < bound; i++) {
            Param p = new Param();
            String kotlinName = kotlinNames == null ? "" : kotlinNames.get(i);
            boolean kotlinOptional = kotlin && (KotlinClasses.nullable(m, i)
                    || kotlinDefaulted.contains(Integer.valueOf(i)));
            // A default is applied only to query parameters and headers (the
            // bridge's mask tests their presence); a defaulted body or part is
            // still required, or null would reach Kotlin's own null check.
            boolean kotlinNullable = kotlin && KotlinClasses.nullable(m, i);
            p.javaType = RestClientAnnotationProcessor.javaTypeFor(paramTypes[i], null);
            // The ERASED name drives code generation below, because every check
            // there compares against exact names like "java.util.Map". The
            // generic form is kept separately, for validation only: the
            // descriptor erases List<Note> to java.util.List, and accepting that
            // is how a body of DTOs got through.
            String genericType = genericParams == null || genericParams[i] == null
                    ? null
                    : RestClientAnnotationProcessor.javaTypeFor(paramTypes[i], genericParams[i]);
            Map<String, AnnotationValues> annotations = i < paramAnnotations.size()
                    ? paramAnnotations.get(i) : Collections.<String, AnnotationValues>emptyMap();
            p.annotations = annotations;
            AnnotationValues pathVariable = annotations.get(PATH_VARIABLE);
            AnnotationValues requestParam = annotations.get(REQUEST_PARAM);
            AnnotationValues requestHeader = annotations.get(REQUEST_HEADER);
            AnnotationValues requestBody = annotations.get(REQUEST_BODY);
            AnnotationValues requestPart = annotations.get(REQUEST_PART);
            AnnotationValues principal = annotations.get(AUTHENTICATION_PRINCIPAL);
            AnnotationValues form = annotations.get(MODEL_ATTRIBUTE);
            // EXACTLY one. The chain below is priority-ordered, so a parameter
            // carrying both @RequestHeader("Authorization") and @RequestParam("token")
            // silently bound whichever came first and read from a source the
            // declaration does not name -- which for an authentication input is the
            // difference between a header a proxy controls and a query string the
            // caller writes. The contract client processor already refuses this.
            int bindings = (pathVariable != null ? 1 : 0) + (requestParam != null ? 1 : 0)
                    + (requestHeader != null ? 1 : 0) + (requestBody != null ? 1 : 0)
                    + (requestPart != null ? 1 : 0) + (principal != null ? 1 : 0) + (form != null ? 1 : 0);
            if (bindings > 1) {
                ctx.error(cls, "Parameter " + (i + 1) + " of " + cls.getBinaryName() + "."
                        + m.getName() + " carries more than one binding annotation. One "
                        + "parameter reads from one place: keep @PathVariable, "
                        + "@RequestParam, @RequestHeader, @RequestPart, @RequestBody or "
                        + "@AuthenticationPrincipal, and drop the others.");
                return null;
            }
            if (form != null) {
                p.kind = "FORM";
                p.name = form.getStringOrDefault("value", "");
                if (p.name.length() == 0) {
                    p.name = form.getStringOrDefault("name", "");
                }
                if (p.name.length() == 0) {
                    // Spring's convention: the simple type name, first letter lowered.
                    String simple = p.javaType.substring(Math.max(p.javaType.lastIndexOf('.'),
                            p.javaType.lastIndexOf('$')) + 1);
                    p.name = simple.length() == 0 ? simple
                            : Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
                }
                p.local = "cn1Form" + i;
                if (!p.name.matches("[A-Za-z][A-Za-z0-9_]*")) { ctx.error(cls, "@ModelAttribute requires a simple nonempty name"); return null; }
                if (!formNames.add(p.name)) {
                    ctx.error(cls, "Duplicate @ModelAttribute name '" + p.name + "' on "
                            + cls.getBinaryName() + "." + m.getName()
                            + "; each form parameter on a route needs a distinct name");
                    return null;
                }
                try { p.formBinding = MvcForms.binding(ctx, p.javaType, p.name, p.local); }
                catch (IllegalArgumentException error) { ctx.error(cls, error.getMessage()); return null; }
            } else if ((MVC + "Model").equals(p.javaType)) {
                p.kind = "MODEL";
            } else if ((MVC + "BindingResult").equals(p.javaType)) {
                if (i == 0 || !"FORM".equals(route.params.get(i - 1).kind)) { ctx.error(cls, "BindingResult must immediately follow @ModelAttribute"); return null; }
                p.kind = "ERRORS"; p.local = route.params.get(i - 1).local + "Errors";
            } else if (pathVariable != null) {
                p.kind = "PATH";
                p.name = pathVariable.getStringOrDefault("value", "");
                if (p.name.length() == 0) {
                    p.name = kotlinName;
                }
                p.defaultValue = pathVariable.getStringOrDefault("defaultValue", "");
                p.variableIndex = variableNames.indexOf(p.name);
                if (p.name.length() == 0) {
                    // Parameter names are not in the class file unless javac was told to
                    // keep them, and a router that guessed would bind the wrong value in
                    // silence. Naming it is one word and removes the whole question.
                    ctx.error(cls, "@PathVariable needs the variable name, as "
                            + "@PathVariable(\"id\"): " + cls.getBinaryName() + "."
                            + m.getName());
                    return null;
                }
                if (p.variableIndex < 0) {
                    ctx.error(cls, "@PathVariable(\"" + p.name + "\") does not appear in the "
                            + "route " + route.pattern + " on " + cls.getBinaryName() + "."
                            + m.getName());
                    return null;
                }
            } else if (requestParam != null) {
                p.kind = "QUERY";
                p.name = requestParam.getStringOrDefault("value", "");
                p.defaultValue = requestParam.getStringOrDefault("defaultValue", "");
                p.explicitDefault = requestParam.get("defaultValue") != null;
                // As Spring: naming a default makes the binding optional, "" included.
                p.required = requestParam.getBoolOrDefault("required", true) && !p.explicitDefault
                        && !kotlinOptional;
                if (p.name.length() == 0) {
                    p.name = kotlinName;
                }
                if (!p.explicitDefault && kotlinDefaulted.contains(Integer.valueOf(i))) {
                    p.kotlinBit = i;
                }
                if ("java.util.List".equals(p.javaType) && genericType != null
                        && !"java.util.List<java.lang.String>".equals(genericType)) {
                    ctx.error(cls, "A multi-value @RequestParam is List<String> or String[]; "
                            + cls.getBinaryName() + "." + m.getName() + " declares "
                            + genericType);
                    return null;
                }
                if (p.name.length() == 0) {
                    ctx.error(cls, "@RequestParam needs the parameter name: "
                            + cls.getBinaryName() + "." + m.getName());
                    return null;
                }
            } else if (requestHeader != null) {
                p.kind = "HEADER";
                p.name = requestHeader.getStringOrDefault("value", "");
                p.defaultValue = requestHeader.getStringOrDefault("defaultValue", "");
                p.explicitDefault = requestHeader.get("defaultValue") != null;
                // As Spring: naming a default makes the binding optional, "" included.
                p.required = requestHeader.getBoolOrDefault("required", true) && !p.explicitDefault
                        && !kotlinOptional;
                if (p.name.length() == 0) {
                    p.name = kotlinName;
                }
                if (!p.explicitDefault && kotlinDefaulted.contains(Integer.valueOf(i))) {
                    p.kotlinBit = i;
                }
                if (p.name.length() == 0) {
                    ctx.error(cls, "@RequestHeader needs the header name: "
                            + cls.getBinaryName() + "." + m.getName());
                    return null;
                }
            } else if (requestBody != null) {
                p.kind = "BODY";
                p.required = requestBody.getBoolOrDefault("required", true) && !kotlinNullable;
            } else if (requestPart != null) {
                p.kind = "PART";
                p.name = requestPart.getStringOrDefault("value", "");
                p.required = requestPart.getBoolOrDefault("required", true) && !kotlinNullable;
                if (p.name.length() == 0) {
                    p.name = kotlinName;
                }
                if (p.name.length() == 0) {
                    ctx.error(cls, "@RequestPart needs the part name: "
                            + cls.getBinaryName() + "." + m.getName());
                    return null;
                }
                if (!isPartType(p.javaType)) {
                    ctx.error(cls, "Cannot bind " + p.javaType + " from a multipart part on "
                            + cls.getBinaryName() + "." + m.getName() + ". A @RequestPart "
                            + "parameter is a HttpServer.Part, a byte[] or a String.");
                    return null;
                }
            } else if (principal != null) {
                if (paramTypes[i].getSort() != Type.OBJECT) {
                    // A principal is an object, and the binding hands over null
                    // when it is not of the declared type -- which an int or an
                    // array cannot hold or be tested for.
                    ctx.error(cls, "@AuthenticationPrincipal parameter " + (i + 1) + " of "
                            + cls.getBinaryName() + "." + m.getName() + " is a " + p.javaType
                            + ". Declare the type of the principal -- UserDetails, usually -- "
                            + "which is null when nobody of that type is signed in.");
                    return null;
                }
                p.kind = "PRINCIPAL";
                securityParameters.add(new Object[] {cls, "@AuthenticationPrincipal parameter "
                        + (i + 1) + " of " + cls.getBinaryName() + "." + m.getName()});
            } else if (isRequestType(p.javaType)) {
                // The escape hatch: a handler that needs something this binding does not
                // model takes the Request itself, exactly as it would have before.
                p.kind = "REQUEST";
            } else if (AUTHENTICATION_TYPE.equals(p.javaType)) {
                p.kind = "AUTHENTICATION";
                securityParameters.add(new Object[] {cls, "The Authentication parameter "
                        + (i + 1) + " of " + cls.getBinaryName() + "." + m.getName()});
            } else if (CSRF_TOKEN_TYPE.equals(p.javaType)) {
                p.kind = "CSRF";
                securityParameters.add(new Object[] {cls, "The CsrfToken parameter "
                        + (i + 1) + " of " + cls.getBinaryName() + "." + m.getName()});
            } else {
                ctx.error(cls, "Parameter " + (i + 1) + " of " + cls.getBinaryName() + "."
                        + m.getName() + " has no binding annotation. Annotate it with "
                        + "@PathVariable, @RequestParam, @RequestHeader, @RequestPart, "
                        + "@RequestBody or @AuthenticationPrincipal, or declare it as "
                        + "HttpServer.Request, Authentication or CsrfToken");
                return null;
            }
            p.genericJavaType = genericType;
            // A Kotlin default says what a missing value means; the handler gets it.
            if (p.kotlinBit < 0 && optionalCannotBeAbsent(p)) {
                ctx.error(cls, "Parameter " + (i + 1) + " of " + cls.getBinaryName() + "."
                        + m.getName() + " is declared required=false but is a " + p.javaType
                        + ", which cannot hold \"absent\": the converter substitutes 0 or "
                        + "false and the handler cannot tell that from a client that sent "
                        + "one. Give it a defaultValue, so the code says what a missing "
                        + "value means. (A boxed type would carry null, but path, query "
                        + "and header parameters bind to String and the primitives only, "
                        + "so that is not a way out here.)");
                return null;
            }
            String badKey = "BODY".equals(p.kind) ? unusableMapKey(genericType) : null;
            if ("BODY".equals(p.kind) && !"java.lang.String".equals(p.javaType)
                    && (badKey != null || !bodyElementsAreDecoded(genericType)
                    || !isBindable(p.javaType, p.kind))) {
                // Not a shape the parser hands over as it is -- one of the
                // application's classes, or a container of them, or of a type the
                // parser does not produce (Integer, Date, an enum). Spring binds
                // those through Jackson; here the build writes the codec, and a
                // shape it cannot write one for is refused with the reason.
                String bodyType = genericType != null ? genericType : p.javaType;
                String why = codecs(ctx).checkRead(bodyType);
                if (why == null) {
                    p.genericJavaType = bodyType;
                    p.codecRead = codecs(ctx).readStatements(bodyType, "parsed", "com.codename1"
                            + ".impl.backend.JsonCodec.Path.ROOT", "null", "-1", "0", "target", "");
                    p.codecStream = codecs(ctx).streamStatements(bodyType, "cn1Stream", "target", "");
                    if (!prepareValidation(cls, m, p, annotations, genericType, i, route, ctx)) {
                        return null;
                    }
                    route.params.add(p);
                    continue;
                }
                if (badKey == null) {
                    ctx.error(cls, "Cannot bind " + bodyType + " from the body on "
                            + cls.getBinaryName() + "." + m.getName() + ": it holds " + why + ".");
                    return null;
                }
            }
            if (badKey != null) {
                // Separate from the element rule below, and with its own message,
                // because Long is a perfectly good body VALUE -- every JSON
                // integer arrives as one -- and only wrong as a KEY. The element
                // check therefore approves Map<Long,String>, and the emitted
                // shape check walks values() alone, so the map reached the
                // handler with keys that violate its own declaration.
                ctx.error(cls, "Cannot bind " + genericType + " from the body on "
                        + cls.getBinaryName() + "." + m.getName() + ". A JSON object's "
                        + "names are strings, so " + badKey + " keys arrive as String: "
                        + "iterating them as the declared type throws and get(" + badKey
                        + ") silently misses the value the client sent. Key the map by "
                        + "String.");
                return null;
            }
            if ("BODY".equals(p.kind) && !bodyElementsAreDecoded(genericType)) {
                ctx.error(cls, "Cannot bind " + genericType + " from the body on "
                        + cls.getBinaryName() + "." + m.getName() + ". A body is decoded "
                        + "by the JSON parser, which produces Map, List, String, Long, "
                        + "Double and Boolean -- so the elements arrive as Map and "
                        + "iterating them as the declared type throws, answering 500 "
                        + "from an endpoint that packaged cleanly. Take Map or "
                        + "List<Map> and convert, or use a @RestClient contract, which "
                        + "generates the codecs.");
                return null;
            }
            if (!"REQUEST".equals(p.kind) && !"PART".equals(p.kind) && !isSecurityKind(p.kind) && !isMvcKind(p.kind)
                    && !isBindable(p.javaType, p.kind)) {
                ctx.error(cls, "Cannot bind " + p.javaType + " from the request on "
                        + cls.getBinaryName() + "." + m.getName() + ". Path, query and "
                        + "header values bind to String, the primitive types and their "
                        + "wrappers, a query parameter also to List<String> or String[]; a body "
                        + "binds to String or java.util.Map");
                return null;
            }
            // A default that is not a value of the parameter's type. The generated
            // to<Type> answers its fallback for anything unparseable, so
            // defaultValue="oops" on an int became 0 -- and because the default is
            // NON-EMPTY the required-value guard is skipped too, so an absent
            // parameter called the handler with a number the controller never
            // wrote. This is the author's own configuration, not a client's input,
            // and it is wrong at build time or never.
            if (p.defaultValue != null && p.defaultValue.length() > 0
                    && !defaultParsesAs(unboxed(p.javaType), p.defaultValue)) {
                ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " declares "
                        + "defaultValue=\"" + p.defaultValue + "\" for a " + p.javaType
                        + " parameter, which is not a " + p.javaType + ". It would be "
                        + "silently replaced by zero, and the handler would run on a "
                        + "value nobody wrote.");
                return null;
            }
            if (!prepareValidation(cls, m, p, annotations, genericType, i, route, ctx)) {
                return null;
            }
            route.params.add(p);
        }
        for (Param p : route.params) {
            if (p.kotlinBit >= 0) {
                // No '$' in the bridge's name, so a nested controller's bridge is
                // a top-level class the generated router can name.
                route.kotlinBridge = declaring.getInternalName().replace('$', '_') + "Cn1KotlinCalls";
                String earlier = kotlinBridgeOwners.put(route.kotlinBridge, declaring.getInternalName());
                if (earlier != null && !earlier.equals(declaring.getInternalName())) {
                    ctx.error(cls, declaring.getBinaryName() + " and " + earlier.replace('/', '.')
                            + " would share the Kotlin defaults bridge "
                            + route.kotlinBridge.replace('/', '.')
                            + " ('$' and '_' both become '_'); rename one of them");
                    return null;
                }
                Map<String, MethodInfo> calls = kotlinBridges.get(route.kotlinBridge);
                if (calls == null) {
                    calls = new LinkedHashMap<String, MethodInfo>();
                    kotlinBridges.put(route.kotlinBridge, calls);
                }
                calls.put(kotlinDefaults.getName() + kotlinDefaults.getDescriptor(), kotlinDefaults);
                break;
            }
        }

        // The generic signature, not just the descriptor: the descriptor erases
        // List<Note> to java.util.List, and the check below would then approve
        // the container without ever looking at what is IN it.
        route.returnJavaType = RestClientAnnotationProcessor.javaTypeFor(
                Type.getReturnType(m.getDescriptor()), returnSignature(m.getSignature()));
        String kotlinResult = route.suspend
                ? KotlinClasses.continuationResult(genericParams == null ? null
                        : genericParams[paramTypes.length - 1])
                : returnSignature(m.getSignature());
        if (route.suspend) {
            if (kotlinResult == null) {
                ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " is a suspend "
                        + "function whose result type the class file does not record");
                return null;
            }
            route.returnJavaType = "Lkotlin/Unit;".equals(kotlinResult) ? "void"
                    : RestClientAnnotationProcessor.javaTypeFor(
                            Type.getType(erase(kotlinResult)), kotlinResult);
        }
        if (kotlin && kotlinResult != null && kotlinResult.startsWith(KotlinClasses.FLOW_SIG)) {
            // Spring answers a Flow of objects as a JSON array; collected
            // first here, then written like a List of the same elements.
            route.flow = true;
            String element = kotlinResult.substring(KotlinClasses.FLOW_SIG.length() + 1,
                    kotlinResult.length() - 2);
            if (element.startsWith("+") || element.startsWith("-")) {
                element = element.substring(1);
            }
            route.returnJavaType = RestClientAnnotationProcessor.javaTypeFor(
                    Type.getType("Ljava/util/List;"), "Ljava/util/List<" + element + ">;");
        }
        // A return type this router can actually turn into JSON. Anything else
        // reached Json.write as an unknown object and came out as the QUOTED
        // result of its toString() -- "com.example.Note@1a2b3c" where the caller
        // expected an object -- while the build and the request both reported
        // success. This processor has no DTO codec generation (the @RestClient
        // half does), so the honest answer today is to refuse the shape rather
        // than emit JSON nobody can use.
        if (route.returnJavaType != null
                && route.returnJavaType.startsWith("java.util.concurrent.Future")) {
            // Named on its own rather than left to the generic refusal below: the
            // shape comes from @Async, whose woven stub returns the queued task at
            // once, and the route would send that task instead of its result --
            // a success with a bogus body, the work's failure lost. Spring MVC
            // does not await a plain Future either.
            ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " returns a "
                    + "java.util.concurrent.Future. A route answers with what its method "
                    + "returns, and an @Async method returns before its work is done, so "
                    + "the client would get the pending task, not the result. Return the "
                    + "value itself -- the request already runs on its own thread -- or "
                    + "start the work and return an id to ask about it by.");
            return null;
        }
        AnnotationValues limit = m.getAnnotation(REQUEST_BODY_LIMIT);
        if (limit == null) {
            limit = cls.getClassAnnotation(REQUEST_BODY_LIMIT);
        }
        if (limit != null) {
            Object bytes = limit.get("value");
            route.bodyLimit = bytes instanceof Number ? ((Number) bytes).longValue() : -1;
            if (route.bodyLimit < 0) {
                ctx.error(cls, "@RequestBodyLimit must be 0 or more bytes: " + cls.getBinaryName()
                        + "." + m.getName());
                return null;
            }
        }
        route.view = cls.getClassAnnotation(MVC_CONTROLLER) != null
                && cls.getClassAnnotation(PKG + "ResponseBody;") == null
                && m.getAnnotation(PKG + "ResponseBody;") == null
                && ("java.lang.String".equals(route.returnJavaType) || (MVC + "ModelAndView").equals(route.returnJavaType));
        if (!route.view && !isEncodableReturn(route.returnJavaType, ctx)) {
            // One of the application's classes, or a container of them: written
            // through a codec the build generates for it, as Jackson would write
            // it for a Spring controller.
            String why = codecs(ctx).checkWrite(route.returnJavaType);
            if (why != null) {
                ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " returns "
                        + route.returnJavaType + ", which the generated router cannot write "
                        + "as JSON: it holds " + why + ".");
                return null;
            }
            route.codecWrite = codecs(ctx).writeStatements(route.returnJavaType, "result",
                    "0", "");
        }
        AnnotationValues status = m.getAnnotation(RESPONSE_STATUS);
        // ResponseStatus documents that a value-returning method answers 200 and a
        // void one answers 204. Defaulting to 200 for both made the annotation's
        // own javadoc wrong about the case it exists to describe.
        // Under cn1.web.springEmptyResponses a void method answers as Spring MVC
        // does, 200 with an empty body; a port's clients may test for exactly that.
        int implied = "void".equals(route.returnJavaType)
                ? (springEmptyResponses(ctx) ? 200 : 204) : 200;
        route.status = status == null ? implied : status.getIntOrDefault("value", implied);
        route.nullStatus = springEmptyResponses(ctx) ? route.status : 404;
        // A typo here is copied straight into the generated router, and neither
        // writer questions it: HTTP/1 emits it as the status line and HTTP/2
        // submits it as :status, so a handler that worked perfectly answers with
        // something the client rejects or cannot frame. Three digits is the whole
        // of what HTTP defines.
        // A method that builds its OWN Response carries its own status, and
        // emitRoute returns that Response untouched -- so @ResponseStatus(201) on
        // such a method reads like a promise and sends whatever the handler put in
        // the object, usually 200. Refused rather than applied: overwriting the
        // status of a Response the handler constructed would be the more
        // surprising of the two, since it may already carry headers and a body
        // chosen to match it.
        if (status != null && isResponseType(route.returnJavaType)) {
            ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " returns a "
                    + "Response AND declares @ResponseStatus(" + route.status + "). The "
                    + "Response carries its own status, and that is the one that gets "
                    + "sent, so the annotation would be silently ignored. Set the status "
                    + "on the Response, or return a value and keep the annotation.");
            return null;
        }
        if (route.status < 200 || route.status > 599) {
            ctx.error(cls, cls.getBinaryName() + "." + m.getName() + " declares "
                    + "@ResponseStatus(" + route.status + "), which cannot be a handler's "
                    + "answer: a generated route sends ONE response, so it has to be a "
                    + "final status between 200 and 599. A 1xx is interim -- the client "
                    + "would go on waiting for the final response, and 101 is not legal "
                    + "over HTTP/2 at all.");
            return null;
        }
        return route;
    }

    /**
     * Whether every type argument of a body type is something the JSON parser
     * actually produces. It answers Map for an object, List for an array, and
     * String/Long/Double/Boolean for the scalars -- so a List<Note> is a list of
     * Map at runtime, and the first use of an element as a Note throws.
     */
    /* package-private, not private: RestServerAnnotationProcessor decodes bodies
       with the same parser and therefore needs the identical rule. One copy, so
       the two halves cannot drift into disagreeing about what a body may hold. */
    static boolean bodyElementsAreDecoded(String javaType) {
        if (javaType == null) {
            return true;
        }
        int lt = javaType.indexOf('<');
        if (lt < 0) {
            return true;                      // raw, so nothing was claimed
        }
        int end = javaType.lastIndexOf('>');
        if (end <= lt) {
            return true;
        }
        List<String> args = splitTypeArguments(javaType.substring(lt + 1, end));
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.startsWith("?")) {
                continue;                     // a wildcard claims nothing either
            }
            if (!PARSED_JSON_TYPES.contains(arg) && !bodyElementsAreDecoded(arg)) {
                return false;
            }
            int inner = arg.indexOf('<');
            String rawArg = inner < 0 ? arg : arg.substring(0, inner);
            if (!PARSED_JSON_TYPES.contains(rawArg)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The first map key type in this declaration that a JSON body cannot produce,
     * or null when every one of them is usable.
     *
     * Recursive, because the map need not be the outer type: List<Map<Long,?>> has
     * the same problem one level down. Object and a wildcard claim nothing, so
     * they are fine; String is what actually arrives.
     */
    static String unusableMapKey(String javaType) {
        if (javaType == null) {
            return null;
        }
        int lt = javaType.indexOf('<');
        int end = javaType.lastIndexOf('>');
        if (lt < 0 || end <= lt) {
            return null;
        }
        List<String> args = splitTypeArguments(javaType.substring(lt + 1, end));
        if ("java.util.Map".equals(javaType.substring(0, lt)) && args.size() == 2) {
            // A BOUNDED wildcard is not the same as an unbounded one. Exempting
            // anything beginning with '?' let Map<? extends Long, V> through,
            // and that bound is still a promise that every key is a Long -- so
            // `for (Long key : body.keySet())` compiles and then fails on the
            // Strings a JSON object really produces. Only the unbounded ? claims
            // nothing; a bound is judged exactly like a spelled-out type.
            String key = args.get(0).trim();
            if (!"?".equals(key)) {
                // Already normalised by splitTypeArguments, so "? extends Long"
                // arrives here as Long and only a genuinely unbounded wildcard
                // is still spelled "?". One rule, in one place.
                int inner = key.indexOf('<');
                String rawKey = inner < 0 ? key : key.substring(0, inner);
                if (!"java.lang.String".equals(rawKey)
                        && !"java.lang.Object".equals(rawKey)) {
                    return rawKey;
                }
            }
        }
        for (int i = 0; i < args.size(); i++) {
            String nested = unusableMapKey(args.get(i));
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    /** What Json.parse produces, and therefore all a body can be made of. */
    private static final Set<String> PARSED_JSON_TYPES = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList(
                    "java.lang.Object", "java.lang.String", "java.lang.Long",
                    "java.lang.Double", "java.lang.Boolean",
                    "java.util.Map", "java.util.List")));

    private static boolean isBindable(String javaType, String kind) {
        if ("BODY".equals(kind)) {
            return "java.lang.String".equals(javaType) || "java.util.Map".equals(javaType)
                    || "java.util.List".equals(javaType);
        }
        if ("QUERY".equals(kind) && isMultiValue(javaType)) {
            return true;
        }
        javaType = unboxed(javaType);
        return "java.lang.String".equals(javaType) || "int".equals(javaType)
                || "long".equals(javaType) || "boolean".equals(javaType)
                || "double".equals(javaType) || "float".equals(javaType)
                || "short".equals(javaType) || "byte".equals(javaType);
    }

    /**
     * Records one `@WebSocketMapping`, refusing everything the generated entry
     * point could not honour.
     *
     * Every refusal here is a build error rather than a start-up one, and that is
     * the point: an endpoint that does not implement WebSocket, or a path two
     * endpoints both claim, produces a server that starts and then serves the
     * wrong thing -- or nothing -- at a path the author believes is covered.
     */
    private void processWebSocket(AnnotatedClass cls, ProcessorContext ctx) {
        // Same stale-class guard the controller path uses: Maven leaves the old
        // .class behind when a source file is deleted without a clean, and an
        // endpoint that no longer exists would go on being registered.
        if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                ctx.getSourceEncoding())) {
            return;
        }
        if (cls.isInterface() || cls.isAbstract()) {
            ctx.error(cls, "@WebSocketMapping must be a concrete class: " + cls.getBinaryName());
            return;
        }
        // THE WHOLE HIERARCHY, not just the interfaces declared here. An endpoint
        // that extends a base class implementing WebSocket, or implements a
        // subinterface of it, is assignable to WebSocket and the registration this
        // generates would be valid -- but a direct-interface check calls it a
        // build error. The same walk implementsWritable already does.
        if (!implementsWebSocket(ctx, cls, new LinkedHashSet<String>())) {
            ctx.error(cls, "@WebSocketMapping must implement com.codename1.backend.WebSocket: "
                    + cls.getBinaryName());
            return;
        }
        List<String> paths = pathsOf(cls.getClassAnnotation(WEBSOCKET_MAPPING));
        List<String> bases = pathsOf(cls.getClassAnnotation(REQUEST_MAPPING));
        if (bases.isEmpty()) {
            bases.add("");
        }
        if (paths.isEmpty()) {
            paths.add("");
        }
        for (String base : bases) {
            for (String path : paths) {
                String full = joinPaths(base, path);
                if (full.length() == 0 || full.charAt(0) != '/') {
                    ctx.error(cls, "@WebSocketMapping path must start with '/': "
                            + cls.getBinaryName() + " -> \"" + full + "\"");
                    return;
                }
                if (full.indexOf('%') >= 0) {
                    // The upgrade looks up the CANONICAL path -- unreserved escapes
                    // decoded, the rest upper-cased -- so a mapping spelled with
                    // an escape is a key nothing matches, and one that evades the
                    // duplicate check against its decoded twin. Write the path out.
                    ctx.error(cls, "@WebSocketMapping path must not contain a percent "
                            + "escape; write the characters themselves: "
                            + cls.getBinaryName() + " -> \"" + full + "\"");
                    return;
                }
                if (full.indexOf('?') >= 0) {
                    // tryUpgrade strips the query before it looks a path up, so a
                    // mapping with one in it goes into the route map under a key
                    // nothing can ever match: the application builds, starts, and
                    // the endpoint is simply unreachable. Refusing at build time
                    // is the only place this is visible.
                    ctx.error(cls, "@WebSocketMapping path must not carry a query string, "
                            + "because routing matches the path alone: "
                            + cls.getBinaryName() + " -> \"" + full + "\"");
                    return;
                }
                WebSocketEndpoint existing = webSockets.get(full);
                if (existing != null && !existing.binaryName.equals(cls.getBinaryName())) {
                    ctx.error(cls, "two websocket endpoints claim " + full + ": "
                            + existing.binaryName + " and " + cls.getBinaryName());
                    return;
                }
                WebSocketEndpoint endpoint = new WebSocketEndpoint();
                endpoint.binaryName = cls.getBinaryName();
                endpoint.sourceName = cls.getSourceName();
                endpoint.packageName =
                        RestClientAnnotationProcessor.packageOf(endpoint.binaryName);
                endpoint.path = full;
                Object limit = cls.getClassAnnotation(WEBSOCKET_MAPPING).get("maxMessageBytes");
                endpoint.maxMessageBytes = limit instanceof Number ? ((Number) limit).longValue() : 0;
                if (endpoint.maxMessageBytes < 0) {
                    ctx.error(cls, "@WebSocketMapping maxMessageBytes must be positive, or 0 for "
                            + "the server's cap: " + cls.getBinaryName());
                    return;
                }
                webSockets.put(full, endpoint);
            }
        }
    }

    /// The class's own `@RequestMapping`, or else the nearest one up the
    /// hierarchy -- superclasses first, then interfaces -- as Spring merges a
    /// base controller's mapping into the subclass that declares none.
    private static AnnotationValues inheritedClassMapping(ProcessorContext ctx,
            AnnotatedClass cls) {
        Set<String> seen = new LinkedHashSet<String>();
        List<AnnotatedClass> order = new ArrayList<AnnotatedClass>();
        hierarchy(ctx, cls, seen, order);
        for (AnnotatedClass c : order) {
            AnnotationValues v = c.getClassAnnotation(REQUEST_MAPPING);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /// Every handler of the controller, inherited ones included.
    ///
    /// A method is taken once per name and descriptor. Its mapping and its
    /// parameter annotations come from the most derived declaration that maps
    /// it -- the class itself, then its superclasses, then its interfaces --
    /// and it is routed only if the class really has a public, concrete
    /// implementation of it, the one the router will call. That is Spring's
    /// rule for a base controller and for an API interface that carries the
    /// mappings. A generic interface method is matched by its erased
    /// descriptor, so a mapping on `get(T)` reaches only a bridge, which is
    /// synthetic and skipped: put such a mapping on the class.
    private static List<MethodInfo> mappedMethods(ProcessorContext ctx, AnnotatedClass cls) {
        Set<String> seen = new LinkedHashSet<String>();
        List<AnnotatedClass> order = new ArrayList<AnnotatedClass>();
        hierarchy(ctx, cls, seen, order);
        Map<String, MethodInfo> implementation = new LinkedHashMap<String, MethodInfo>();
        for (AnnotatedClass c : order) {
            if (c.isInterface()) {
                continue;
            }
            for (MethodInfo m : c.getMethods()) {
                String key = m.getName() + m.getDescriptor();
                if (!implementation.containsKey(key) && !m.isAbstract()) {
                    implementation.put(key, m);
                }
            }
        }
        Map<String, MethodInfo> mapped = new LinkedHashMap<String, MethodInfo>();
        for (AnnotatedClass c : order) {
            for (MethodInfo m : c.getMethods()) {
                String key = m.getName() + m.getDescriptor();
                if (mapped.containsKey(key) || !isMapped(m)) {
                    continue;
                }
                MethodInfo impl = implementation.get(key);
                if (impl == null || !impl.isPublic() || impl.isStatic() || impl.isSynthetic()) {
                    continue;
                }
                mapped.put(key, m);
            }
        }
        // The class's own unmapped methods still go through the loop, which
        // skips them; keeping them costs nothing and keeps its order.
        List<MethodInfo> out = new ArrayList<MethodInfo>(mapped.values());
        for (MethodInfo m : cls.getMethods()) {
            if (!mapped.containsKey(m.getName() + m.getDescriptor())) {
                out.add(m);
            }
        }
        return out;
    }

    private static boolean isMapped(MethodInfo m) {
        if (m.getAnnotation(REQUEST_MAPPING) != null) {
            return true;
        }
        for (String annotation : MAPPINGS.keySet()) {
            if (m.getAnnotation(annotation) != null) {
                return true;
            }
        }
        return false;
    }

    /// The class, its superclasses up to Object, then every interface, each once.
    /// The class in `cls`'s hierarchy that declares `m` -- `cls` itself unless
    /// the handler is inherited. Falls back to `cls` when none is found.
    private static AnnotatedClass kotlinDeclaring(ProcessorContext ctx, AnnotatedClass cls, MethodInfo m) {
        for (MethodInfo own : cls.getMethods()) {
            if (own == m) {
                return cls;
            }
        }
        Set<String> seen = new LinkedHashSet<String>();
        List<AnnotatedClass> order = new ArrayList<AnnotatedClass>();
        hierarchy(ctx, cls, seen, order);
        for (AnnotatedClass c : order) {
            for (MethodInfo own : c.getMethods()) {
                if (own == m) {
                    return c;
                }
            }
        }
        // A class from the compile classpath is parsed again on each walk, so
        // its MethodInfo is a different object: match by signature instead,
        // preferring the class that holds the defaults twin (where Kotlin keeps
        // the defaults an override cannot restate), else the first declaring.
        AnnotatedClass first = null;
        for (AnnotatedClass c : order) {
            for (MethodInfo own : c.getMethods()) {
                if (own.isStatic() == m.isStatic() && own.getName().equals(m.getName())
                        && own.getDescriptor().equals(m.getDescriptor())) {
                    if (KotlinClasses.defaultsMethod(c, own) != null) {
                        return c;
                    }
                    if (first == null) {
                        first = c;
                    }
                }
            }
        }
        return first == null ? cls : first;
    }

    static void hierarchy(ProcessorContext ctx, AnnotatedClass cls, Set<String> seen,
            List<AnnotatedClass> order) {
        List<AnnotatedClass> supers = new ArrayList<AnnotatedClass>();
        AnnotatedClass c = cls;
        while (c != null) {
            supers.add(c);
            String parent = c.getSuperInternalName();
            if (parent == null || "java/lang/Object".equals(parent) || !seen.add(parent)) {
                break;
            }
            c = resolve(ctx, parent);
        }
        order.addAll(supers);
        List<String> pending = new ArrayList<String>();
        for (AnnotatedClass s : supers) {
            pending.addAll(s.getInterfaceInternalNames());
        }
        for (int i = 0 ; i < pending.size() ; i++) {
            String itf = pending.get(i);
            if (!seen.add(itf)) {
                continue;
            }
            AnnotatedClass resolved = resolve(ctx, itf);
            if (resolved != null) {
                order.add(resolved);
                pending.addAll(resolved.getInterfaceInternalNames());
            }
        }
    }

    /** Depth-first over superclasses and interfaces, each visited once. */
    private static boolean implementsWebSocket(ProcessorContext ctx, AnnotatedClass cls,
            Set<String> seen) {
        if (cls == null) {
            return false;
        }
        for (String itf : cls.getInterfaceInternalNames()) {
            if (WEBSOCKET_INTERFACE.equals(itf)) {
                return true;
            }
            if (seen.add(itf) && implementsWebSocket(ctx, resolve(ctx, itf), seen)) {
                return true;
            }
        }
        String parent = cls.getSuperInternalName();
        if (parent == null || "java/lang/Object".equals(parent) || !seen.add(parent)) {
            return false;
        }
        return implementsWebSocket(ctx, resolve(ctx, parent), seen);
    }

    /** "/api" + "/chat" -> "/api/chat", with exactly one separator. */
    private static String joinPaths(String base, String path) {
        String left = base == null ? "" : base;
        String right = path == null ? "" : path;
        if (left.endsWith("/")) {
            left = left.substring(0, left.length() - 1);
        }
        if (right.length() > 0 && right.charAt(0) != '/') {
            right = "/" + right;
        }
        String joined = left + right;
        return joined.length() == 0 ? "/" : joined;
    }

    /// The comma separated media types `name` lists on the method's mapping, or
    /// on the class's when the method names none; null when neither does.
    private static String mediaTypes(AnnotationValues method, AnnotationValues cls, String name) {
        String own = joined(method, name);
        return own != null ? own : joined(cls, name);
    }

    private static String joined(AnnotationValues values, String name) {
        List<String> items = stringsOf(values, name);
        if (items.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (String item : items) {
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(item.trim());
        }
        return out.toString();
    }

    /// The expression that builds a `@CrossOrigin` policy, or null for none.
    /// `value` is Spring's alias of `origins`, so it wins when given.
    private static String crossOriginPolicy(AnnotationValues values, String routeMethod) {
        if (values == null) {
            return null;
        }
        // No methods named means the mapping's own, as in Spring -- not every verb, which
        // a preflight for a method no route serves would otherwise be granted.
        List<String> methods = stringsOf(values, "methods");
        if (methods.isEmpty() && routeMethod != null && !"*".equals(routeMethod)
                && routeMethod.length() > 0) {
            methods = "GET".equals(routeMethod) ? Arrays.asList("GET", "HEAD")
                    : Collections.singletonList(routeMethod);
        }
        List<String> origins = stringsOf(values, "value");
        if (origins.isEmpty()) {
            origins = values.get("origins") == null ? Collections.singletonList("*") : stringsOf(values, "origins");
        }
        List<String> headers = values.get("allowedHeaders") == null ? Collections.singletonList("*")
                : stringsOf(values, "allowedHeaders");
        return "com.codename1.backend.Cors.policy(" + stringArray(origins) + ", "
                + stringArray(methods) + ", " + stringArray(headers) + ", "
                + stringArray(stringsOf(values, "exposedHeaders")) + ", "
                + values.getBoolOrDefault("allowCredentials", false) + ", "
                + values.getIntOrDefault("maxAge", 1800) + ")";
    }

    private static String stringArray(List<String> items) {
        StringBuilder out = new StringBuilder("new String[] {");
        for (int i = 0; i < items.size(); i++) {
            out.append(i > 0 ? ", " : "").append(quote(items.get(i)));
        }
        return out.append('}').toString();
    }

    private static List<String> stringsOf(AnnotationValues values, String name) {
        List<String> out = new ArrayList<String>();
        Object value = values == null ? null : values.get(name);
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                out.add(String.valueOf(item));
            }
        } else if (value instanceof Object[]) {
            for (Object item : (Object[]) value) {
                out.add(String.valueOf(item));
            }
        } else if (value != null) {
            out.add(String.valueOf(value));
        }
        return out;
    }

    private static List<String> pathsOf(AnnotationValues values) {
        List<String> out = new ArrayList<String>();
        if (values == null) {
            return out;
        }
        Object value = values.get("value");
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                out.add(String.valueOf(item));
            }
        } else if (value instanceof Object[]) {
            for (Object item : (Object[]) value) {
                out.add(String.valueOf(item));
            }
        } else if (value != null) {
            out.add(String.valueOf(value));
        }
        return out;
    }

    /** Joins a class-level base with a method-level path, without doubling the slash. */
    private static String join(String base, String path) {
        String left = base == null ? "" : base.trim();
        String right = path == null ? "" : path.trim();
        while (left.endsWith("/")) {
            left = left.substring(0, left.length() - 1);
        }
        // Every request target begins with "/", so a RELATIVE class prefix built
        // a route no request could ever equal: @RequestMapping("api") plus
        // "/users" produced "api/users", and /api/users answered 404 from an
        // endpoint that packaged perfectly. The method-level half was normalised
        // this way already; the class-level half was not.
        if (left.length() > 0 && !left.startsWith("/")) {
            left = "/" + left;
        }
        if (right.length() == 0) {
            return left.length() == 0 ? "/" : left;
        }
        if (!right.startsWith("/")) {
            right = "/" + right;
        }
        return left + right;
    }

    @Override
    public void finish(ProcessorContext ctx) throws ProcessingException {
        if (ctx.hasErrors()) {
            return;
        }
        // The beans FIRST: the controllers and endpoints are beans too, and the
        // classes are rewritten before anything generated here is compiled
        // against them.
        beans = BackendBeans.prepare(ctx);
        if (ctx.hasErrors()) {
            return;
        }
        // A module with only websocket endpoints is a real server and needs an
        // entry point exactly as much as one with only controllers does. Guarding
        // on controllers alone left it with no main at all -- and the failure is
        // that the build succeeds and produces nothing runnable. The same goes
        // for one whose only work is scheduled jobs, MCP tools or managed
        // resources -- the management endpoints serve those.
        // And one that asked only for the management endpoints: health, metrics
        // and Prometheus are a server's whole job for a sidecar.
        settings = BackendSettings.resolve(ctx);
        if (ctx.hasErrors()) {
            return;
        }
        if (!securityParameters.isEmpty() && !beans.hasSecurityChains()) {
            // Not a harmless null: the handler was written to act on who is
            // signed in, and with no chain nobody ever is -- so it would run for
            // everyone as though for nobody, which is the mistake a security
            // check is there to prevent.
            for (Object[] use : securityParameters) {
                ctx.error((AnnotatedClass) use[0], use[1] + " is filled in by the security "
                        + "layer, and this module declares no SecurityFilterChain bean, so "
                        + "nobody ever signs in and it would always be null. Declare a "
                        + "@Bean method returning a SecurityFilterChain built from the "
                        + "HttpSecurity it is handed.");
            }
            return;
        }
        // And one that only serves files: a static root in a properties file is
        // a server the runtime builds a router for.
        boolean staticFiles = settings.values.containsKey("cn1.static.root")
                || applicationPropertyKnown(ctx, "cn1.static.root");
        // A worker that only consumes messages is a server too: nothing else
        // would start its listeners.
        if (controllers.isEmpty() && webSockets.isEmpty() && !beans.hasJobs()
                && !beans.hasListeners() && !beans.hasTools() && !beans.hasManaged()
                && !beans.hasGraphQL() && !beans.hasGrpc() && !beans.hasRouterFunctions()
                && beans.syncRules().isEmpty()
                && !settings.management
                && !settings.corsProxy && !staticFiles) {
            // NOTHING LEFT, so a marker from an earlier build has to go. Maven
            // keeps target/classes across a build without clean, and returning
            // early without this left the marker naming a bootstrap that still
            // chains the routers compiled beside it -- the endpoints of
            // controllers that no longer exist, packaged and served.
            //
            // The generated classes themselves are left alone on purpose: with no
            // marker nothing names them as an entry point, and deleting .class
            // files by pattern out of an output directory this processor does not
            // own is a worse trade than leaving them unreferenced.
            File marker = new File(ctx.getOutputClassDir(), MAIN_CLASS_RESOURCE);
            if (marker.isFile() && !marker.delete()) {
                ctx.getLog().warn("could not remove the stale " + MAIN_CLASS_RESOURCE
                        + "; a build without clean may still package a backend entry "
                        + "point for controllers that no longer exist");
            }
            File record = new File(ctx.getOutputClassDir(), WIRING_RESOURCE);
            if (record.isFile() && !record.delete()) {
                ctx.getLog().warn("could not remove the stale " + WIRING_RESOURCE);
            }
            return;
        }
        checkSyncRules(ctx);
        resolveTelemetry(ctx);
        resolveVirtualThreadStack(ctx);
        if (ctx.hasErrors()) {
            return;
        }
        Map<String, String> sources = new LinkedHashMap<String, String>();
        for (Controller c : controllers.values()) {
            String router = qualify(c.packageName, c.routerSimpleName);
            // The same check the bootstrap gets below, for the same reason: a class
            // of this name already in that package is overwritten in the output
            // directory by the one compiled here, silently, because what is
            // generated compiles perfectly well. Guarding only the bootstrap left
            // every <Controller>Router able to replace a real class.
            if (isNotOurOwnOutput(ctx, router)) {
                ctx.error(router + " already exists, and the router generated for "
                        + c.binaryName + " would replace it. Rename that class, or "
                        + "rename the controller.");
                return;
            }
            sources.put(router, generateRouter(c));
        }
        // WHERE THE ENTRY POINT GOES. The first controller's package, as before --
        // but a module may now have websocket endpoints and no controller at all,
        // and this used to be an unguarded iterator().next() on an empty map.
        String entryPackage = !controllers.isEmpty()
                ? controllers.values().iterator().next().packageName
                : !webSockets.isEmpty() ? webSockets.values().iterator().next().packageName
                : beans.entryPackage;
        if (entryPackage == null) {
            // A server built from settings alone (cn1.corsProxy.enabled,
            // cn1.static.root) with no bean to borrow a package from: the
            // entry point goes in the default package rather than failing.
            entryPackage = "";
        }
        String bootstrap = qualify(entryPackage, "BackendApplication");
        // A class of this name already in that package would be OVERWRITTEN in the
        // output directory by the one compiled below -- silently, because the
        // generated source compiles perfectly well. The packaged application then
        // runs this bootstrap instead of the developer's own, dropping whatever
        // startup it did: TLS, middleware, pooling. Refusing is the only safe
        // answer, since there is no way to tell which one they meant.
        if (isNotOurOwnOutput(ctx, bootstrap)) {
            ctx.error(entryPackage + ".BackendApplication already "
                    + "exists, and the generated entry point would replace it. Rename "
                    + "that class, or move the controllers into another package.");
            return;
        }
        String wiring = qualify(entryPackage, BackendWiringWriter.CLASS_NAME);
        if (isNotOurOwnOutput(ctx, wiring)) {
            ctx.error(wiring + " already exists, and the wiring generated for this module "
                    + "would replace it. Rename that class.");
            return;
        }
        // Json.read(body, Release.class) in the application's own code: each class
        // it names gets a codec, as a route's body does.
        JsonCallSites.scan(ctx, codecs(ctx));
        if (ctx.hasErrors()) {
            return;
        }
        // The shared set, not only this processor's: the bean processor's tools
        // may have added classes, and the dispatcher compiled last must know them.
        if (codecs != null || ctx.getAttribute("cn1.backend.jsonCodecs") != null) {
            Map<String, String> codecSources = codecs(ctx).sources();
            if (ctx.hasErrors()) {
                return;
            }
            for (String codec : codecSources.keySet()) {
                if (isNotOurOwnOutput(ctx, codec)) {
                    ctx.error(codec + " already exists, and the JSON codec generated under "
                            + "that name would replace it. Rename that class.");
                    return;
                }
            }
            sources.putAll(codecSources);
        }
        // The OpenAPI document, from the route table just checked. After the codecs:
        // the schemas walk their model and must not add a codec of their own.
        String openApi = controllers.isEmpty() ? null : openApiDocument(ctx);
        if (ctx.hasErrors()) {
            return;
        }
        boolean serveOpenApi = openApi != null && (devTools
                || (settings != null && settings.openApi));
        if (serveOpenApi) {
            String holder = qualify(entryPackage, OPENAPI_CLASS);
            if (isNotOurOwnOutput(ctx, holder)) {
                ctx.error(holder + " already exists, and the OpenAPI document generated "
                        + "under that name would replace it. Rename that class.");
                return;
            }
            sources.put(holder, openApiSource(entryPackage, openApi));
            openApiHolder = holder;
        } else {
            openApiHolder = null;
        }
        for (Object[] pending : pendingAdvice) {
            AnnotatedClass cls = (AnnotatedClass) pending[0];
            @SuppressWarnings("unchecked")
            List<BackendExceptionHandlers.Handler> handlers = (List<BackendExceptionHandlers.Handler>) pending[1];
            AnnotationValues advice = (AnnotationValues) pending[2];
            adviceSources.put(BackendExceptionHandlers.adapterName(cls.getBinaryName()),
                    BackendExceptionHandlers.adapter(cls, handlers, advice,
                            BackendExceptionHandlers.selected(ctx, advice, controllerClasses)));
        }
        pendingAdvice.clear();
        Map<String, String> extra = new LinkedHashMap<String, String>(adviceSources);
        if (validation != null) {
            extra.putAll(validation.sources());
        }
        for (String generated : extra.keySet()) {
            if (isNotOurOwnOutput(ctx, generated)) {
                ctx.error(generated + " already exists, and the class generated under that "
                        + "name would replace it. Rename that class.");
                return;
            }
        }
        sources.putAll(extra);
        boolean hasViews = false;
        for (Controller controller : controllers.values()) for (Route route : controller.routes) hasViews |= route.view;
        // A module whose only templates are its mails has no route that
        // returns a view; they are compiled all the same, and nothing of the
        // MVC support for requests (the assets) comes with them.
        boolean mailViews = MvcTemplates.hasMailTemplates(ctx);
        if (hasViews || hasMvcControllers() || mailViews) {
            try {
                Map<String, String> mvcSources = hasViews || mailViews ? new MvcTemplates(ctx).sources() : new LinkedHashMap<String, String>();
                if (hasViews || hasMvcControllers()) mvcSources.putAll(MvcAssets.sources(MvcTemplates.projectDirectory(ctx)));
                for (String generated : mvcSources.keySet()) if (isNotOurOwnOutput(ctx, generated)) {
                    ctx.error("Generated MVC class would overwrite " + generated); return;
                }
                sources.putAll(mvcSources);
                if (hasViews || hasMvcControllers()) ctx.setAttribute("cn1.backend.mvc", Boolean.TRUE);
            }
            catch (IllegalArgumentException error) { ctx.error(error.getMessage()); return; }
        }
        daos = hasGeneratedDaos(ctx);
        Object cli = ctx.getAttribute(CommandAnnotationProcessor.CLI_APPLICATION_ATTRIBUTE);
        cliApplication = cli instanceof String ? (String) cli : null;
        Object name = ctx.getAttribute(CommandAnnotationProcessor.CLI_NAME_ATTRIBUTE);
        cliName = name instanceof String ? (String) name : null;
        sources.put(wiring, generateWiring(entryPackage));
        boolean usesKotlinCoroutines = false;
        boolean usesKotlinFlow = false;
        for (Controller controller : controllers.values()) {
            for (Route route : controller.routes) {
                usesKotlinCoroutines |= route.suspend || route.flow;
                usesKotlinFlow |= route.flow;
            }
        }
        if (usesKotlinCoroutines) {
            sources.put(KOTLIN_SUSPEND, KotlinClasses.coroutinesSource(KOTLIN_SUSPEND, usesKotlinFlow));
        }
        sources.put(bootstrap, generateBootstrap(entryPackage));
        try {
            List<File> cp = new ArrayList<File>();
            cp.add(ctx.getOutputClassDir());
            for (String element : ctx.getCompileClasspath()) {
                cp.add(new File(element));
            }
            writeKotlinBridges(ctx);
            JavaSourceCompiler.compile(sources, ctx.getOutputClassDir(), cp);
            MvcAssets.removeObsoleteClasses(ctx.getOutputClassDir(), sources.keySet());
            ctx.emitResource(MAIN_CLASS_RESOURCE, asciiBytes(bootstrap));
            ctx.emitResource(WIRING_RESOURCE, asciiBytes(wiringRecord(entryPackage)));
            File services = new File(ctx.getOutputClassDir(), CODEC_SERVICE_RESOURCE);
            if (codecs != null && codecs.hasRegistry()) {
                // Read only by the JVM runtime, when nothing installed a registry:
                // a plain JUnit test calling Json.read gets the same codecs as one
                // that started a test context, whatever order the tests run in
                // (#6240). ParparVM never reads it; its entry point installs.
                ctx.emitResource(CODEC_SERVICE_RESOURCE, asciiBytes(BackendJsonCodecs.REGISTRY + "\n"));
            } else if (services.isFile() && !services.delete()) {
                ctx.getLog().warn("could not remove the stale " + CODEC_SERVICE_RESOURCE);
            }
            // The class path copy ships in the artifact, so only a build that
            // serves the document carries it: a packaged server that did not ask
            // must not hand its whole API surface to whoever unzips it. The copy
            // under target/ never ships, and is always current -- or gone.
            if (openApiHolder != null) {
                ctx.emitResource(OPENAPI_RESOURCE, asciiBytes(openApi));
            }
            writeOpenApiFile(ctx, openApi);
        } catch (IOException ioe) {
            throw new ProcessingException("Could not compile the generated @RestController "
                    + "sources: " + ioe.getMessage(), ioe);
        }
        ctx.getLog().info("cn1: generated " + controllers.size() + " @RestController router(s) and "
                + bootstrap);
    }

    private static byte[] asciiBytes(String value) {
        try {
            return value.getBytes("UTF-8");
        } catch (UnsupportedEncodingException err) {
            throw new IllegalStateException("UTF-8 is required of every VM", err);
        }
    }

    private static String qualify(String pkg, String simple) {
        return pkg.length() == 0 ? simple : pkg + "." + simple;
    }

    /**
     * The router for one controller.
     *
     * Routes are emitted grouped by HTTP method and, within a group, static routes
     * before dynamic ones. A static route is a single byte compare; a dynamic one
     * pays for a prefix compare first, so an unrelated request leaves without
     * allocating anything.
     */
    private static String generateRouter(Controller c) {
        StringBuilder sb = new StringBuilder();
        if (c.packageName.length() > 0) {
            sb.append("package ").append(c.packageName).append(";\n\n");
        }
        sb.append("// Generated from @RestController on ").append(c.binaryName)
          .append(". Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        boolean local = !c.handlers.isEmpty();
        boolean crossOrigin = false;
        for (Route route : c.routes) {
            crossOrigin |= route.cors != null;
        }
        sb.append("public final class ").append(c.routerSimpleName)
          .append(" implements com.codename1.backend.HttpServer.Handler,\n")
          .append("        com.codename1.backend.web.ControllerHooks.Invocation")
          .append(local ? ", com.codename1.backend.web.ExceptionResolver" : "")
          .append(crossOrigin ? ", com.codename1.backend.web.CorsRoutes" : "")
          .append(", com.codename1.backend.web.RouteMatcher").append(" {\n\n");

        List<Route> ordered = new ArrayList<Route>(c.routes);
        Collections.sort(ordered, new java.util.Comparator<Route>() {
            public int compare(Route a, Route b) {
                // HEAD before GET, because a GET block also answers HEAD and
                // dispatch returns on the first block that matches. Alphabetically
                // GET comes first, which would have made a controller's explicit
                // HEAD route unreachable the moment the GET fallback was added --
                // the fallback swallowing the specific case it defers to.
                int byMethod = methodRank(a.httpMethod) - methodRank(b.httpMethod);
                if (byMethod == 0) {
                    byMethod = a.httpMethod.compareTo(b.httpMethod);
                }
                if (byMethod != 0) {
                    return byMethod;
                }
                // Static routes first: they answer without touching the heap, and a
                // dynamic route whose prefix also matches must not take the request
                // from one that matches exactly.
                int byKind = (a.after.isEmpty() ? 0 : 1) - (b.after.isEmpty() ? 0 : 1);
                if (byKind != 0) {
                    return byKind;
                }
                // A catch-all after every other dynamic route: /files/{id}/info
                // must not lose /files/42/info to /files/{path:.+}, whichever
                // pattern is spelled longer.
                int byGreedy = (a.greedyLast ? 1 : 0) - (b.greedyLast ? 1 : 0);
                if (byGreedy != 0) {
                    return byGreedy;
                }
                return b.pattern.length() - a.pattern.length();
            }
        });

        for (int i = 0; i < ordered.size(); i++) {
            Route route = ordered.get(i);
            sb.append("    private static final byte[] P").append(i).append(" = ")
              .append(byteArrayLiteral(route.after.isEmpty() ? route.pattern : route.prefix))
              .append("; // ").append(route.httpMethod).append(' ').append(route.pattern)
              .append('\n');
            if (!route.after.isEmpty()) {
                sb.append("    private static final String[] A").append(i).append(" = ")
                  .append(stringArrayLiteral(route.after)).append(";\n");
            }
            if (route.cors != null) {
                sb.append("    private static final com.codename1.backend.Cors C").append(i).append(" = ")
                  .append(route.cors).append(";\n");
            }
            sb.append("    private static final com.codename1.backend.web.HandlerMethod H").append(i)
              .append(" = new com.codename1.backend.web.HandlerMethod(").append(quote(c.binaryName))
              .append(", ").append(quote(route.javaMethod)).append(", ")
              .append(quote(route.httpMethod)).append(", ").append(quote(shown(route)))
              .append(");\n");
        }

        // The SOURCE name, qualified: the router sits in the controller's package,
        // but a member class is Notes.Api there and not Notes$Api, which javac
        // reads as a top-level identifier it cannot find.
        sb.append("\n    private final ").append(c.sourceName).append(" impl;\n");
        // The interceptors and global exception handlers, from the wiring; empty
        // for a router built on its own.
        sb.append("    private final com.codename1.backend.web.ControllerHooks cn1Hooks;\n\n");
        sb.append("    public ").append(c.routerSimpleName).append("(").append(c.sourceName)
          .append(" impl) {\n        this(impl, com.codename1.backend.web.ControllerHooks.none());\n    }\n\n");
        sb.append("    public ").append(c.routerSimpleName).append("(").append(c.sourceName)
          .append(" impl, com.codename1.backend.web.ControllerHooks hooks) {\n")
          .append("        this.impl = impl;\n        this.cn1Hooks = hooks;\n    }\n\n");

        // throws Exception because Handler does: a controller method that reads a
        // database throws IOException, and a router that could not pass it on would
        // force every handler to swallow its own errors.
        if (crossOrigin) {
            // The route a request is for -- for a preflight, the one its
            // Access-Control-Request-Method asks about -- matched the way handle()
            // matches it, so the server can apply that route's policy.
            sb.append("    public com.codename1.backend.Cors corsPolicy(com.codename1.backend.HttpServer.Request request) {\n");
            sb.append("        String httpMethod = request.getMethod();\n");
            sb.append("        String asked = request.getHeader(\"Access-Control-Request-Method\");\n");
            sb.append("        if (\"OPTIONS\".equals(httpMethod) && asked != null) httpMethod = asked.trim();\n");
            for (int i = 0; i < ordered.size(); i++) {
                Route route = ordered.get(i);
                if (route.cors == null) {
                    continue;
                }
                sb.append("        if ((\"").append(route.httpMethod).append("\".equals(httpMethod)")
                  .append("GET".equals(route.httpMethod) ? " || \"HEAD\".equals(httpMethod)" : "").append(") && ");
                if (route.after.isEmpty()) {
                    sb.append("request.pathIs(P").append(i).append(")");
                } else {
                    sb.append("request.pathStartsWith(P").append(i).append(") && bindPath(request.pathFrom(P")
                      .append(i).append(".length), A").append(i).append(", ").append(route.greedyLast)
                      .append(", ").append(route.emptyLast).append(", ").append(route.slashed).append(") != null");
                }
                sb.append(") return C").append(i).append(";\n");
            }
            // A preflight asking for a method no route here serves, on a path a
            // route with a policy does serve, is answered by that policy: its
            // method list refuses it with 403, as Spring's CorsProcessor does. With
            // no policy at all it fell through to a 404.
            sb.append("        if (\"OPTIONS\".equals(request.getMethod()) && asked != null) {\n");
            for (int i = 0; i < ordered.size(); i++) {
                Route route = ordered.get(i);
                if (route.cors == null) {
                    continue;
                }
                sb.append("            if (");
                if (route.after.isEmpty()) {
                    sb.append("request.pathIs(P").append(i).append(")");
                } else {
                    sb.append("request.pathStartsWith(P").append(i).append(") && bindPath(request.pathFrom(P")
                      .append(i).append(".length), A").append(i).append(", ").append(route.greedyLast)
                      .append(", ").append(route.emptyLast).append(", ").append(route.slashed).append(") != null");
                }
                sb.append(") return C").append(i).append(";\n");
            }
            sb.append("        }\n");
            sb.append("        return null;\n    }\n\n");
        }
        // The route handle() would pick, matched as handle() matches -- the same
        // order, HEAD taking a GET route, a malformed escape matching nothing --
        // and nothing run: for a caller that must judge a call before making it,
        // and for the server, which reads the route's body limit from the head.
        sb.append("    private int cn1MatchIndex(com.codename1.backend.HttpServer.Request request) {\n");
        sb.append("        if (!wellFormedEscapes(request.getTarget()) || !targetIsUtf8(request.getTarget())) return -1;\n");
        sb.append("        String httpMethod = request.getMethod();\n");
        for (int i = 0; i < ordered.size(); i++) {
            Route route = ordered.get(i);
            sb.append("        if ((\"").append(route.httpMethod).append("\".equals(httpMethod)")
              .append("GET".equals(route.httpMethod) ? " || \"HEAD\".equals(httpMethod)" : "").append(") && ");
            if (route.after.isEmpty()) {
                sb.append("request.pathIs(P").append(i).append(")");
            } else {
                sb.append("request.pathStartsWith(P").append(i).append(") && bindPath(request.pathFrom(P")
                  .append(i).append(".length), A").append(i).append(", ").append(route.greedyLast)
                  .append(", ").append(route.emptyLast).append(", ").append(route.slashed).append(") != null");
            }
            sb.append(") return ").append(i).append(";\n");
        }
        sb.append("        return -1;\n    }\n\n");
        sb.append("    private static final String[] CN1_TEMPLATES = {");
        for (int i = 0; i < ordered.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(quote(shown(ordered.get(i))));
        }
        sb.append("};\n");
        sb.append("    private static final long[] CN1_BODY_LIMITS = {");
        for (int i = 0; i < ordered.size(); i++) {
            sb.append(i == 0 ? "" : ", ").append(ordered.get(i).bodyLimit).append('L');
        }
        sb.append("};\n\n");
        sb.append("    public String matchRoute(com.codename1.backend.HttpServer.Request request) {\n")
          .append("        int i = cn1MatchIndex(request);\n")
          .append("        return i < 0 ? null : CN1_TEMPLATES[i];\n    }\n\n");
        sb.append("    public long bodyLimit(com.codename1.backend.HttpServer.Request request) {\n")
          .append("        int i = cn1MatchIndex(request);\n")
          .append("        return i < 0 ? -2L : CN1_BODY_LIMITS[i];\n    }\n\n");
        sb.append("    public com.codename1.backend.HttpServer.Response handle(\n")
          .append("            com.codename1.backend.HttpServer.Request request) throws Exception {\n");
        sb.append("        String httpMethod = request.getMethod();\n");
        // Checked ONCE, here, rather than inside the matcher: bindFrom answers a
        // boolean, so a decoder that refused would only turn a malformed escape
        // into "no route" -- a 404 for what is a syntax error the client can fix.
        sb.append("        if (!wellFormedEscapes(request.getTarget())\n");
        sb.append("                || !targetIsUtf8(request.getTarget())) {\n");
        sb.append("            return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
        sb.append("                    utf8(\"malformed percent-escape in the request target\"));\n");
        sb.append("        }\n");

        String current = null;
        boolean open = false;
        for (int i = 0; i < ordered.size(); i++) {
            Route route = ordered.get(i);
            if (!route.httpMethod.equals(current)) {
                if (open) {
                    sb.append("        }\n");
                }
                sb.append("        if (\"").append(route.httpMethod)
                  .append("\".equals(httpMethod)");
                if ("GET".equals(route.httpMethod)) {
                    // A HEAD asks what a GET would answer, so a GET route is the
                    // route for it -- the server routes HEAD and its writer already
                    // suppresses the body and reports the length a GET would have
                    // sent. Without this, a controller declaring only @GetMapping
                    // answered 404 to every HEAD, which breaks the health checks and
                    // cache probes that use it, and disagrees with the Spring-style
                    // semantics these annotations borrow. An explicit @RequestMapping
                    // for HEAD still wins: its own block is emitted separately and
                    // dispatch returns on the first that matches.
                    sb.append(" || \"HEAD\".equals(httpMethod)");
                }
                sb.append(") {\n");
                current = route.httpMethod;
                open = true;
            }
            emitMatch(sb, route, i, local);
        }
        if (open) {
            sb.append("        }\n");
        }
        sb.append("        // No route here. Returning null lets the server answer 404, and\n");
        sb.append("        // lets another router be tried first when several are chained.\n");
        sb.append("        return null;\n    }\n\n");
        // Each route's binding and call, in a method of its own so the hooks can
        // run it in the middle of the interceptors and exception handlers.
        sb.append("    public com.codename1.backend.HttpServer.Response proceed(int route,\n")
          .append("            com.codename1.backend.HttpServer.Request request, String[] bound)\n")
          .append("            throws Exception {\n        switch (route) {\n");
        for (int i = 0; i < ordered.size(); i++) {
            sb.append("            case ").append(i).append(": return cn1Route").append(i)
              .append("(request, bound);\n");
        }
        sb.append("            default: return null;\n        }\n    }\n\n");
        for (int i = 0; i < ordered.size(); i++) {
            Route route = ordered.get(i);
            sb.append("    // ").append(route.httpMethod).append(' ').append(route.pattern)
              .append(" -> ").append(route.javaMethod).append('\n');
            sb.append("    private com.codename1.backend.HttpServer.Response cn1Route").append(i)
              .append("(\n            com.codename1.backend.HttpServer.Request request, ")
              .append("String[] bound) throws Exception {\n");
            emitRoute(sb, route, i, c);
            sb.append("    }\n\n");
            if (usesEncoder(route)) {
                emitEncoder(sb, route, i);
            }
        }
        if (local) {
            sb.append("    public com.codename1.backend.HttpServer.Response resolve(\n")
              .append("            com.codename1.backend.HttpServer.Request request,\n")
              .append("            com.codename1.backend.web.HandlerMethod handler,\n")
              .append("            Exception failure) throws Exception {\n");
            sb.append(BackendExceptionHandlers.dispatch(c.handlers, "        "));
            sb.append("    }\n\n");
        }
        emitRouterHelpers(sb);
        sb.append("}\n");
        return sb.toString();
    }

    /// The test for one route inside handle(), and the hand-off to its method:
    /// straight to it while there is nothing to run around it, otherwise through
    /// the hooks.
    private static void emitMatch(StringBuilder sb, Route route, int index, boolean local) {
        String pad = "                ";
        String bound = "null";
        if (route.after.isEmpty()) {
            sb.append("            if (request.pathIs(P").append(index).append(")) {\n");
        } else {
            sb.append("            if (request.pathStartsWith(P").append(index).append(")) {\n");
            sb.append(pad).append("String[] bound = bindPath(request.pathFrom(P").append(index)
              .append(".length), A").append(index).append(", ").append(route.greedyLast)
              .append(", ").append(route.emptyLast).append(", ").append(route.slashed).append(");\n");
            sb.append(pad).append("if (bound != null) {\n");
            pad = "                    ";
            bound = "bound";
        }
        String hooked = "cn1Hooks.invoke(request, H" + index + ", this, " + index + ", " + bound
                + ", " + (local ? "this" : "null") + ")";
        if (local || route.validates) {
            sb.append(pad).append("return ").append(hooked).append(";\n");
        } else {
            sb.append(pad).append("return cn1Hooks.isEmpty() ? cn1Route").append(index)
              .append("(request, ").append(bound).append(")\n").append(pad).append("        : ")
              .append(hooked).append(";\n");
        }
        if (!route.after.isEmpty()) {
            sb.append("                }\n");
        }
        sb.append("            }\n");
    }

    private static void emitRoute(StringBuilder sb, Route route, int index, Controller c) {
        String pad = "        ";
        // The TEMPLATE names the span, never the path: /pets/7 and /pets/8 are
        // one operation, and a trace backend grouping by path would give every id
        // its own. Emitted in EVERY build, not only a traced one: a program can
        // install a tracer itself (Tracing.install(OtlpTracer.open(...))), and a
        // router that never named its routes merged them all under "GET". It
        // costs one static read with no tracer -- Tracing is linked by HttpServer
        // regardless -- and it is the OTLP tracer, not this hook, that a build
        // without @OpenTelemetry leaves out.
        sb.append(pad).append("com.codename1.backend.Tracing.route(")
          .append(quote(shown(route))).append(");\n");

        if (route.consumes != null) {
            sb.append(pad).append("if (!com.codename1.backend.web.MediaTypes.consumable(request.getHeader(\"Content-Type\"), ")
              .append(quote(route.consumes)).append(")) return request.frameworkError(415, \"Unsupported Media Type\");\n");
        }
        if (route.produces != null) {
            sb.append(pad).append("if (!com.codename1.backend.web.MediaTypes.acceptable(request.getHeader(\"Accept\"), ")
              .append(quote(route.produces)).append(")) return request.frameworkError(406, \"Not Acceptable\");\n");
        }
        emitPartGuards(sb, route, pad);
        emitRequiredGuards(sb, route, pad);
        emitScalarGuards(sb, route, pad);
        emitBodyLocals(sb, route, pad);

        boolean needsModel = route.view;
        for (Param p : route.params) needsModel |= isMvcKind(p.kind);
        if (needsModel) sb.append(pad).append("com.codename1.backend.mvc.Model cn1Model = com.codename1.backend.mvc.Html.model(request);\n");
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            if ("FORM".equals(p.kind)) {
                appendIndented(sb, p.formBinding, pad);
                if (i + 1 >= route.params.size() || !"ERRORS".equals(route.params.get(i + 1).kind))
                    sb.append(pad).append("if (").append(p.local).append("Errors.hasErrors()) return request.frameworkError(400, \"Invalid form\");\n");
            }
        }
        StringBuilder args = new StringBuilder();
        boolean principalRead = false;
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            if (i > 0) {
                args.append(", ");
            }
            if ("PRINCIPAL".equals(p.kind) && !principalRead) {
                // Read once, into a local the instanceof test and the cast share.
                principalRead = true;
                sb.append(pad).append("final Object cn1Principal = ").append(SECURITY_SUPPORT)
                  .append(".principal();\n");
            }
            if (p.validation != null || route.suspend) {
                // Bound once, into a local the checks and the call share. A
                // suspend handler's call runs inside an anonymous callback, which
                // can capture only final locals, and the body locals are not.
                String type = BackendJsonCodecs.source(p.genericJavaType != null
                        && "BODY".equals(p.kind) ? p.genericJavaType : p.javaType);
                sb.append(pad).append("final ").append(type).append(" cn1Arg").append(i)
                  .append(" = ").append(argumentExpression(p)).append(";\n");
                args.append("cn1Arg").append(i);
            } else {
                args.append(argumentExpression(p));
            }
        }
        emitValidation(sb, route, pad);

        String kotlinArgs = args.toString();
        if (route.suspend) {
            kotlinArgs = kotlinArgs.length() == 0 ? "cn1Cont" : kotlinArgs + ", cn1Cont";
        }
        String call = route.kotlinBridge == null
                ? "impl." + route.javaMethod + "(" + kotlinArgs + ")"
                : kotlinDefaultsCall(route, kotlinArgs);
        if (route.suspend || route.flow) {
            String body = route.suspend
                    ? KOTLIN_SUSPEND + ".await(new " + KOTLIN_SUSPEND + ".Body() { public Object run("
                      + "kotlin.coroutines.Continuation<Object> cn1Cont) { return " + call + "; } })"
                    : call;
            if (route.flow) {
                body = KOTLIN_SUSPEND + ".collect(" + body + ")";
            }
            call = "void".equals(route.returnJavaType) ? body
                    : "((" + BackendJsonCodecs.source(route.returnJavaType) + ") " + body + ")";
        }
        if (route.view) {
            if ((MVC + "ModelAndView").equals(route.returnJavaType)) {
                sb.append(pad).append(MVC).append("ModelAndView result = ").append(call).append(";\n");
                sb.append(pad).append("if (result == null) return com.codename1.backend.HttpServer.Response.text(404, \"\");\n");
                sb.append(pad).append("cn1Model.addAllAttributes(result.getModel());\n");
                sb.append(pad).append("String view = result.getViewName();\n");
            } else sb.append(pad).append("String view = ").append(call).append(";\n");
            sb.append(pad).append("return com.codename1.generated.mvc.Views.respond(request, view, cn1Model, ").append(route.status).append(");\n");
        } else if ("void".equals(route.returnJavaType)) {
            sb.append(pad).append(call).append(";\n");
            sb.append(pad).append("return request.respond(").append(route.status)
              .append(", \"text/plain\", EMPTY);\n");
        } else if (isResponseType(route.returnJavaType)) {
            // The handler built its own Response; a status annotation would be a lie
            // about something this router no longer controls.
            sb.append(pad).append("return ").append(call).append(";\n");
        } else if ("java.lang.String".equals(route.returnJavaType)) {
            sb.append(pad).append("String result = ").append(call).append(";\n");
            sb.append(pad).append("return result == null ? request.respond(").append(route.nullStatus).append(", \"text/plain\", EMPTY)\n");
            sb.append(pad).append("        : request.respond(").append(route.status)
              .append(", ").append(quote(stringContentType(route.produces))).append(", utf8(result));\n");
        } else if (route.codecWrite != null) {
            // The application's own classes: written straight into the connection's
            // buffer by the codec the build generated, with no Map in between.
            String type = BackendJsonCodecs.source(route.returnJavaType);
            sb.append(pad).append("final ").append(type).append(" result = ").append(call)
              .append(";\n");
            sb.append(pad).append("return result == null ? request.respond(").append(route.nullStatus).append(", \"text/plain\", EMPTY)\n");
            sb.append(pad).append("        : request.respondJson(").append(route.status)
              .append(", result, CN1_ENCODER").append(index).append(");\n");
        } else {
            // Everything else is JSON. respondJson writes into the connection's own
            // Response, so a route that returns a value still allocates only that value.
            sb.append(pad).append("Object result = ").append(call).append(";\n");
            sb.append(pad).append("return result == null ? request.respond(").append(route.nullStatus).append(", \"text/plain\", EMPTY)\n");
            sb.append(pad).append("        : request.respondJson(").append(route.status)
              .append(", result);\n");
        }
    }

    /// The Content-Type a String result is sent with: the first concrete type
    /// the route declares it produces, as Spring answers `produces =
    /// TEXT_HTML_VALUE` with text/html, and text/plain when it declares none.
    /// A text type without a charset gets UTF-8, which is how the String is
    /// encoded.
    static String stringContentType(String produces) {
        if (produces != null) {
            for (String type : produces.split(",")) {
                String t = type.trim();
                if (t.length() == 0 || t.indexOf('*') >= 0) {
                    continue;
                }
                boolean textual = t.regionMatches(true, 0, "text/", 0, 5)
                        || t.regionMatches(true, 0, "application/json", 0, 16)
                        || t.regionMatches(true, 0, "application/xml", 0, 15)
                        || t.regionMatches(true, 0, "application/javascript", 0, 22);
                return textual && t.toLowerCase(java.util.Locale.ROOT).indexOf("charset=") < 0
                        ? t + "; charset=utf-8" : t;
            }
        }
        return "text/plain; charset=utf-8";
    }

    /// The checks of every constrained parameter, before the call. A form
    /// followed by a BindingResult reports into it, as Spring does, and the
    /// method decides; every other failure is a ValidationException, thrown so
    /// an exception handler can shape the answer.
    /// Whether the client sent the defaulted Kotlin query parameter or header `p`.
    private static String kotlinPresent(Param p) {
        return "QUERY".equals(p.kind) ? "request.param(" + quote(p.name) + ") != null"
                : "request.getHeader(" + quote(p.name) + ") != null";
    }

    private static void emitValidation(StringBuilder sb, Route route, String pad) {
        if (!route.validates) {
            return;
        }
        String violations = BackendValidation.VIOLATIONS;
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            boolean toBindingResult = p.validation != null && "FORM".equals(p.kind)
                    && i + 1 < route.params.size() && "ERRORS".equals(route.params.get(i + 1).kind);
            if (toBindingResult) {
                sb.append(pad).append("{\n");
                sb.append(pad).append("    ").append(violations)
                  .append(" cn1Violations = new ").append(violations).append("();\n");
                appendIndented(sb, p.validation, pad + "    ");
                sb.append(pad).append("    for (com.codename1.backend.validation.FieldError cn1Error"
                        + " : cn1Violations.errors()) {\n");
                sb.append(pad).append("        ").append(p.local).append("Errors.rejectValue("
                        + "cn1Error.getField(), cn1Error.getMessage());\n");
                sb.append(pad).append("    }\n");
                sb.append(pad).append("}\n");
            }
        }
        boolean declared = false;
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            if (p.validation == null || "FORM".equals(p.kind) && i + 1 < route.params.size()
                    && "ERRORS".equals(route.params.get(i + 1).kind)) {
                continue;
            }
            if (!declared) {
                declared = true;
                sb.append(pad).append(violations).append(" cn1Violations = new ")
                  .append(violations).append("();\n");
            }
            if (p.kotlinBit >= 0) {
                // A Kotlin default is applied by the bridge, after this: the
                // local holds a placeholder when the client sent nothing, so the
                // checks judge only a value that was sent (the default is the
                // author's, and is not validated, as Spring does not either).
                sb.append(pad).append("if (").append(kotlinPresent(p)).append(") {\n");
                appendIndented(sb, p.validation, pad + "    ");
                sb.append(pad).append("}\n");
            } else {
                appendIndented(sb, p.validation, pad);
            }
        }
        if (declared) {
            sb.append(pad).append("cn1Violations.check();\n");
        }
    }

    /**
     * Refuses a request that omits a binding declared required.
     *
     * Without this the `required` element of RequestParam, RequestHeader and
     * RequestBody was read by nobody: an absent value simply converted to null,
     * or to a primitive zero, and the handler ran as though the client had sent
     * one. Both settings behaved identically, so the annotation documented a
     * check that did not exist. A declared default supplies the value instead,
     * so it makes the parameter satisfiable and no guard is emitted.
     */
    /**
     * Whether this parameter can express "the client did not send it".
     *
     * required=false on a PRIMITIVE cannot: the converter substitutes 0 or false,
     * and the handler has no way to tell that from a client that sent zero. The
     * annotation documents optional as null-bearing, so the declaration promises
     * something the type cannot carry.
     */
    private static boolean optionalCannotBeAbsent(Param p) {
        if (p.required || (p.defaultValue != null && p.defaultValue.length() > 0)) {
            return false;
        }
        if ("PATH".equals(p.kind) || "REQUEST".equals(p.kind) || "BODY".equals(p.kind)
                || "PART".equals(p.kind) || isSecurityKind(p.kind)) {
            return false;
        }
        return p.javaType != null && p.javaType.indexOf('.') < 0
                && !"void".equals(p.javaType);
    }

    /// The part types a `@RequestPart` binds to, in either spelling of the nested
    /// class.
    private static boolean isPartType(String javaType) {
        return "com.codename1.backend.HttpServer.Part".equals(javaType)
                || "com.codename1.backend.HttpServer$Part".equals(javaType)
                || "byte[]".equals(javaType) || "java.lang.String".equals(javaType);
    }

    /**
     * Refuses what the client sent malformed before anything is bound: a body
     * that is not UTF-8 for a body binding, a request parameter that cannot be
     * read, a malformed multipart body, and a String part that is not text. getParts() throws for a body that claims to be
     * multipart and is not, which unguarded would surface as a 500 from inside the
     * argument list -- for what is the client's syntax error.
     */
    private static void emitPartGuards(StringBuilder sb, Route route, String pad) {
        boolean any = false;
        boolean bodyChecked = false;
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            if ("BODY".equals(p.kind)) {
                // Every body binding but byte[] reads it as text, and a binary-typed
                // body is not checked for UTF-8 on arrival, so getBody() throws for
                // one that is not: refused as the client's error before anything
                // reads it. A byte[] binding is the raw octets and must reach the
                // handler whatever they are -- an image, a signed binary webhook --
                // as Spring binds them (issue 6310: this guard answered 400 first).
                if (!bodyChecked && !"byte[]".equals(p.javaType)) {
                    bodyChecked = true;
                    sb.append(pad).append("if (!bodyIsText(request)) {\n");
                    sb.append(pad).append("    return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                    sb.append(pad).append("            utf8(\"The request body is not UTF-8 text\"));\n");
                    sb.append(pad).append("}\n");
                }
                continue;
            }
            if ("QUERY".equals(p.kind)) {
                // A @RequestParam can be a multipart form field, and Request.param
                // throws for a malformed multipart body or a field that is not
                // UTF-8: refused here as the client's error, not left to surface
                // as a 500 from the argument list.
                sb.append(pad).append("String unreadable").append(i).append(" = paramProblem(request, ")
                  .append(quote(p.name)).append(");\n");
                sb.append(pad).append("if (unreadable").append(i).append(" != null) {\n");
                sb.append(pad).append("    return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("            utf8(unreadable").append(i).append("));\n");
                sb.append(pad).append("}\n");
                continue;
            }
            if (!"PART".equals(p.kind)) {
                continue;
            }
            if (!any) {
                any = true;
                sb.append(pad).append("if (!partsWellFormed(request)) {\n");
                sb.append(pad).append("    return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("            utf8(\"The multipart body is malformed\"));\n");
                sb.append(pad).append("}\n");
            }
            if ("java.lang.String".equals(p.javaType)) {
                sb.append(pad).append("if (!partIsText(request.getPart(").append(quote(p.name))
                  .append("))) {\n");
                sb.append(pad).append("    return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("            utf8(").append(quote("The part " + p.name
                        + " is not UTF-8 text")).append("));\n");
                sb.append(pad).append("}\n");
            }
        }
    }

    private static void emitRequiredGuards(StringBuilder sb, Route route, String pad) {
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            if (!p.required || (p.defaultValue != null && p.defaultValue.length() > 0)) {
                continue;
            }
            String test;
            String what;
            if ("QUERY".equals(p.kind) && isMultiValue(p.javaType)) {
                test = "request.params(" + quote(p.name) + ").isEmpty()";
                what = "query parameter " + p.name;
            } else if ("QUERY".equals(p.kind)) {
                // A required wrapper sent empty converts to null, which Spring
                // reports as the parameter missing; a String keeps "".
                test = "request.param(" + quote(p.name) + ") == null"
                        + (!unboxed(p.javaType).equals(p.javaType)
                        ? " || request.param(" + quote(p.name) + ").length() == 0" : "");
                what = "query parameter " + p.name;
            } else if ("HEADER".equals(p.kind)) {
                test = "request.getHeader(" + quote(p.name) + ") == null";
                what = "header " + p.name;
            } else if ("PART".equals(p.kind)) {
                test = "request.getPart(" + quote(p.name) + ") == null";
                what = "part " + p.name;
            } else if ("BODY".equals(p.kind) && "byte[]".equals(p.javaType)) {
                // The octets, never getBody(): that decodes them as UTF-8 and
                // throws on an image or a binary webhook, so a required raw body
                // answered 500 before the handler ran (issue 6310).
                test = "request.getBodyBytes() == null || request.getBodyBytes().length == 0";
                what = "request body";
            } else if ("BODY".equals(p.kind)) {
                // Asked of the bytes: bodyIsText() has passed by now, so they are
                // the text, and an empty String is exactly an empty array. The
                // length, not the array: getBodyBytes() is how a handler takes the
                // array, and the connection stops reusing one that was taken.
                test = "request.getBodyLength() == 0L";
                what = "request body";
            } else {
                // A path variable cannot be absent: the route only matched because
                // the segment was there.
                continue;
            }
            sb.append(pad).append("if (").append(test).append(") {\n");
            sb.append(pad).append("    return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
            sb.append(pad).append("            utf8(").append(quote("Missing required " + what))
              .append("));\n");
            sb.append(pad).append("}\n");
        }
    }

    /**
     * Decodes a structured body into a local, and refuses one that will not parse.
     *
     * bodyAsMap/bodyAsList answer null both for "there was no body" and for "the
     * body was not JSON", and the call site could not tell those apart: malformed
     * client JSON was handed to the controller as a null argument, so it surfaced
     * as a 404, as a 500 from dereferencing it, or as a side effect performed with
     * an argument the client never sent. Only the second case is a 400, so the
     * emptiness test comes first and an absent body stays null for a binding that
     * allows it.
     */
    /**
     * Refuses a scalar binding whose value is present but is not that type.
     *
     * "page=zz" for an int used to bind the annotation's defaultValue, so a client
     * sending a typo got a different page rather than an error, and the handler
     * could not tell the two apart. The annotation says defaultValue is "used when
     * the request omits it", and a malformed value is not an omission -- the same
     * shape of bug as an annotation element nothing reads.
     *
     * Numeric types only. toBoolean maps several spellings to true and everything
     * else to false, which is a convention rather than a parse that can fail.
     */
    private static void emitScalarGuards(StringBuilder sb, Route route, String pad) {
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            String checker = numericChecker(p.javaType);
            if (checker == null) {
                continue;
            }
            String raw;
            String what;
            if ("PATH".equals(p.kind)) {
                raw = "bound[" + p.variableIndex + "]";
                what = "path variable " + p.name;
            } else if ("QUERY".equals(p.kind)) {
                raw = "request.param(" + quote(p.name) + ")";
                what = "query parameter " + p.name;
            } else if ("HEADER".equals(p.kind)) {
                raw = "request.getHeader(" + quote(p.name) + ")";
                what = "header " + p.name;
            } else {
                continue;
            }
            // An empty value is null for a wrapper (see convert), not a bad number.
            String empty = unboxed(p.javaType).equals(p.javaType) ? ""
                    : "!(" + raw + " != null && " + raw + ".length() == 0) && ";
            sb.append(pad).append("if (").append(empty).append('!').append(checker).append('(').append(raw)
              .append(")) {\n");
            sb.append(pad).append("    return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
            sb.append(pad).append("            utf8(").append(quote("The " + what + " is not a valid "
                    + p.javaType)).append("));\n");
            sb.append(pad).append("}\n");
        }
    }

    /** Whether Json.write turns this return type into something other than toString(). */
    private static boolean isEncodableReturn(String javaType, ProcessorContext ctx) {
        return isEncodableReturn(javaType, ctx, true);
    }

    /**
     * @param top whether this is the RETURN type itself rather than something
     *            inside it. void and HttpServer.Response are answers a route can
     *            give; they are not values Json can write. emitRoute handles a
     *            directly returned Response by sending it, so the exemption is
     *            real at the top and false anywhere else -- a
     *            List&lt;Response&gt; reaches the writer's fallback and each
     *            element is emitted as the quoted result of its toString().
     */
    private static boolean isEncodableReturn(String javaType, ProcessorContext ctx,
                                             boolean top) {
        if (javaType == null) {
            return true;
        }
        if ("void".equals(javaType) || isResponseType(javaType)) {
            return top;
        }
        // Arrays before anything else, because both tests below wave them
        // through: a primitive array's name has no dot and a JDK array's name
        // begins with "java.". Json writes byte[] as base64 and has no handling
        // for any other array at all, so int[] or String[] reaches
        // String.valueOf and is written as the JSON STRING "[I@1a2b3c" -- the
        // array's identity, not its contents.
        if (javaType.endsWith("[]")) {
            return "byte[]".equals(javaType);
        }
        String raw = javaType;
        int lt = raw.indexOf('<');
        if (lt >= 0) {
            raw = raw.substring(0, lt);
            // What Json actually writes is the ELEMENTS, so a container is only
            // encodable when they are. java.util.List passes the raw check
            // below on its own name, while every Note inside it comes out as
            // the quoted result of its toString().
            int end = javaType.lastIndexOf('>');
            if (end > lt) {
                List<String> args = splitTypeArguments(javaType.substring(lt + 1, end));
                // A map's KEY is not written the way its values are. Json.writeValue
                // calls String.valueOf on every key whatever its type, so
                // Map<byte[], String> comes back with keys spelled "[B@1a2b3c" and
                // a Map<Note, String> with "com.example.Note@1a2b3c" -- object
                // identity, not data, and different on every run. Checking the key
                // as though it were a value approved both: byte[] and a writable
                // DTO are perfectly good VALUES. This is the return-side twin of
                // the rule that a JSON object's names arrive as strings.
                if ("java.util.Map".equals(raw) && args.size() == 2) {
                    String key = args.get(0);
                    int keyLt = key.indexOf('<');
                    String rawKey = keyLt < 0 ? key : key.substring(0, keyLt);
                    if (!"java.lang.String".equals(rawKey)) {
                        return false;
                    }
                }
                for (int i = 0; i < args.size(); i++) {
                    if (!isEncodableReturn(args.get(i), ctx, false)) {
                        return false;
                    }
                }
            }
        }
        // Only the JDK shapes Json ACTUALLY writes. "Anything under java." was too
        // generous by a wide margin: java.util.Date reaches Json's final branch
        // and comes back as a quoted, implementation-formatted toString(), and
        // java.lang.Object holding a DTO comes back as "com.example.Note@1a2b3c"
        // -- the same defect the DTO check exists to stop, arriving through a
        // wider declared type. This list mirrors the branches of Json.writeValue
        // in order; a type added there belongs here too.
        if ("?".equals(raw)) {
            // A wildcard is UNKNOWN, not primitive, and it has no dot -- so it fell
            // into the branch below and was approved as though it were an int. The
            // handler can then return a Date or a DTO inside a List<?> and Json
            // writes the quoted toString(), which is exactly what this validation
            // refuses when the same thing is declared as List<Object>. Note the
            // asymmetry with a BODY: an unknown element arriving is the client's
            // to shape, while an unknown element leaving is ours to serialise.
            return false;
        }
        if (raw.indexOf('.') < 0) {
            return true;              // a primitive, which is always written as one
        }
        if (JSON_JDK_TYPES.contains(raw)) {
            return true;
        }
        if (raw.startsWith("java.")) {
            return false;             // some other JDK type Json would toString()
        }
        String internal = raw.replace('.', '/');
        AnnotatedClass cls = ctx.lookup(internal);
        if (cls == null) {
            // Not in the index because the index holds only what this project
            // compiles -- so a DTO from a DEPENDENCY landed here and was waved
            // through, and Json wrote it as the quoted result of its toString().
            // The compile classpath is where such a type actually lives, and it
            // is read the same way the index was built: with ASM, so nothing is
            // loaded and no static initialiser runs.
            cls = fromCompileClasspath(ctx, internal);
        }
        if (cls == null) {
            return false;             // cannot be inspected, so cannot be trusted
        }
        // The WHOLE hierarchy, not the directly declared interfaces. Json.writeValue
        // asks `instanceof Writable`, which honours a superclass's implementation
        // and a subinterface of Writable alike -- so checking only what this class
        // declares refused DTO hierarchies the runtime encodes perfectly well, and
        // refused them at BUILD time, which is the worst place to be wrong about
        // what the runtime will do.
        return implementsWritable(ctx, cls, new LinkedHashSet<String>());
    }

    /** Depth-first over superclasses and interfaces, each visited once. */
    private static boolean implementsWritable(ProcessorContext ctx, AnnotatedClass cls,
            Set<String> seen) {
        if (cls == null) {
            return false;
        }
        for (String itf : cls.getInterfaceInternalNames()) {
            if ("com/codename1/backend/Json$Writable".equals(itf)) {
                return true;
            }
            if (seen.add(itf) && implementsWritable(ctx, resolve(ctx, itf), seen)) {
                return true;
            }
        }
        String parent = cls.getSuperInternalName();
        if (parent == null || "java/lang/Object".equals(parent) || !seen.add(parent)) {
            return false;
        }
        return implementsWritable(ctx, resolve(ctx, parent), seen);
    }

    /// A server that stores a synced entity has to say who gets it. Without the
    /// rules none of its writes would be recorded, and devices would show old
    /// rows for good, with nothing failing anywhere.
    private void checkSyncRules(ProcessorContext ctx) {
        int rules = beans.syncRules().size();
        for (BackendBeans.Bean bean : beans.syncRules()) {
            // Asked when a row is written, by a job or at the start as well as by
            // a request, and never absent: without rules nothing would record
            // what the server writes, and devices would keep old rows.
            if (bean.isConditional()) {
                ctx.error(bean.describe() + " extends SyncRules, which can't depend on a profile or a property."
                        + " Declare it always, and inject what differs");
            } else if (BackendBeans.REQUEST.equals(bean.scope) || BackendBeans.SESSION.equals(bean.scope)) {
                ctx.error(bean.describe() + " extends SyncRules, which are asked outside requests too, so they"
                        + " can't have the scope " + bean.scope);
            }
        }
        if (rules > 0 && !beans.hasSecurityChains()) {
            ctx.error(beans.syncRules().get(0).describe() + " answers devices as the user who signed in, and this"
                    + " module declares no SecurityFilterChain bean, so nobody ever does. Declare a bean that"
                    + " says how users sign in");
        }
        if (rules > 1) {
            ctx.error("Several beans extend com.codename1.backend.sync.SyncRules. Declare one");
        }
        // Left by the pass over the entities, which come before the controllers:
        // they are usually in a module the application shares, not in this one.
        Object synced = ctx.getAttribute(OrmAnnotationProcessor.SYNCED_ENTITY);
        if (rules > 0 && synced == null) {
            ctx.error(beans.syncRules().get(0).describe() + " extends SyncRules, and there is no @Synced entity"
                    + " its rules could be about. Annotate the entities that devices keep a copy of");
        }
        if (rules == 0 && synced != null) {
            ctx.error(synced + " is @Synced, so this server needs a bean that extends"
                    + " com.codename1.backend.sync.SyncRules to say which rows each user gets");
        }
    }

    /** The index first, then the compile classpath -- the same order as the caller. */
    static AnnotatedClass resolveClass(ProcessorContext ctx, String internalName) {
        return resolve(ctx, internalName);
    }

    private static AnnotatedClass resolve(ProcessorContext ctx, String internalName) {
        AnnotatedClass found = ctx.lookup(internalName);
        return found != null ? found : fromCompileClasspath(ctx, internalName);
    }

    /**
     * The return portion of a generic method signature, or null when the method
     * carries none. Only the descriptor is guaranteed to exist, and it is the
     * erased form.
     */
    /// A generic signature with its type arguments dropped: a descriptor.
    private static String erase(String signature) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < signature.length(); i++) {
            char c = signature.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (depth == 0) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String returnSignature(String signature) {
        if (signature == null) {
            return null;
        }
        int close = signature.lastIndexOf(')');
        if (close < 0 || close + 1 >= signature.length()) {
            return null;
        }
        return signature.substring(close + 1);
    }

    /**
     * Splits type arguments on their TOP-LEVEL commas, so the two arguments of
     * Map&lt;String, List&lt;Note&gt;&gt; come back whole rather than being cut
     * inside the nested one.
     */
    /* package-private for the same reason as bodyElementsAreDecoded above. */
    static List<String> splitTypeArguments(String args) {
        List<String> out = new ArrayList<String>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                out.add(withoutWildcard(args.substring(start, i).trim()));
                start = i + 1;
            }
        }
        String last = args.substring(start).trim();
        if (last.length() > 0) {
            out.add(withoutWildcard(last));
        }
        return out;
    }

    /**
     * A type argument reduced to what it actually PROMISES about the value.
     *
     * Normalised here, at the one place type arguments are produced, rather than
     * at each of the six consumers -- validation, the element type, the map value
     * type, the encodability walk and the emitted instanceof checks all ask the
     * same question, and a bounded wildcard was being read as "claims nothing" by
     * every one of them. `List<? extends String>` was accepted with no runtime
     * check at all, so `[1]` reached the handler as a list holding a Long and the
     * first typed read answered 500 where a 400 was owed.
     *
     * `? extends T` promises T. `? super T` does NOT: the value may be T or any
     * supertype of it, so the only honest reading is the unbounded one, and a
     * check against T there would reject values the declaration allows.
     */
    private static String withoutWildcard(String arg) {
        if (arg.startsWith("? extends ")) {
            return arg.substring("? extends ".length()).trim();
        }
        if (arg.startsWith("? super ")) {
            return "?";
        }
        return arg;
    }

    /** Whether an annotation's declared default really is a value of that type. */
    private static boolean defaultParsesAs(String javaType, String value) {
        String v = value.trim();
        try {
            if ("int".equals(javaType)) {
                Integer.parseInt(v);
            } else if ("long".equals(javaType)) {
                Long.parseLong(v);
            } else if ("short".equals(javaType)) {
                Short.parseShort(v);
            } else if ("byte".equals(javaType)) {
                Byte.parseByte(v);
            } else if ("double".equals(javaType)) {
                // parseDouble answers infinity for 1e999 rather than throwing, so
                // this branch used to approve a default the RUNTIME guard rejects
                // in the identical spelling: omit the value and the generated
                // converter hands the controller an infinity, send it and the
                // request is a 400. The same rule as the request path, then, and
                // the same test -- the SPELLING decides whether an infinity was
                // meant, because the parsed value cannot tell 1e999 from Infinity.
                double d = Double.parseDouble(v);
                return !Double.isInfinite(d) || spellsInfinity(v);
            } else if ("float".equals(javaType)) {
                // Same rule, and it was wrong here in the other direction:
                // Double.isInfinite was the "did they mean it" test, and
                // Double.parseDouble("1e999") is itself infinite, so every
                // double-overflowing default was read as a deliberate infinity.
                double d = Double.parseDouble(v);
                return !Float.isInfinite((float) d) || spellsInfinity(v);
            } else if ("boolean".equals(javaType)) {
                // The binder accepts only these two, so a default of "yes" would
                // bind false and read as a deliberate choice.
                return "true".equalsIgnoreCase(v) || "false".equalsIgnoreCase(v);
            }
            return true;                  // String and anything else: no parsing
        } catch (NumberFormatException err) {
            return false;
        }
    }

    /**
     * Whether this text asks for an infinity, rather than merely producing one.
     *
     * The same test the generated guards use, deliberately: parseDouble answers
     * infinity for both "Infinity" and "1e999", so only the text tells the two
     * apart, and a default and a request value that disagreed about which is
     * which is exactly the divergence this pair of rules exists to prevent.
     */
    private static boolean spellsInfinity(String value) {
        return value.trim().indexOf("Infinity") >= 0;
    }

    /// The primitive a wrapper binds as -- an absent value is null rather than
    /// zero -- or `javaType` itself.
    static String unboxed(String javaType) {
        if (javaType == null || !javaType.startsWith("java.lang.")) {
            return javaType;
        }
        String simple = javaType.substring(10);
        if ("Integer".equals(simple)) {
            return "int";
        }
        if ("Long".equals(simple) || "Double".equals(simple) || "Float".equals(simple)
                || "Short".equals(simple) || "Byte".equals(simple) || "Boolean".equals(simple)) {
            return simple.toLowerCase(java.util.Locale.ROOT);
        }
        return javaType;
    }

    /// A `@RequestParam` that takes every value of a repeated parameter.
    static boolean isMultiValue(String javaType) {
        return "java.util.List".equals(javaType) || "java.lang.String[]".equals(javaType);
    }

    private static String numericChecker(String javaType) {
        javaType = unboxed(javaType);
        if ("boolean".equals(javaType)) return "parsesBoolean";
        if ("int".equals(javaType)) return "parsesInt";
        if ("long".equals(javaType)) return "parsesLong";
        if ("double".equals(javaType)) return "parsesDouble";
        if ("float".equals(javaType)) return "parsesFloat";
        if ("short".equals(javaType)) return "parsesShort";
        if ("byte".equals(javaType)) return "parsesByte";
        return null;
    }

    private static void emitBodyLocals(StringBuilder sb, Route route, String pad) {
        for (int i = 0; i < route.params.size(); i++) {
            Param p = route.params.get(i);
            if (!"BODY".equals(p.kind) || "java.lang.String".equals(p.javaType)
                    || "byte[]".equals(p.javaType)) {
                // A byte[] body is the raw octets, as Spring binds it -- never a
                // JSON document: a webhook verifies a signature over the exact
                // bytes, and an image is not base64 (issue 6240).
                continue;
            }
            if (p.codecStream != null) {
                // Read from the bytes, with no tree in between. A refusal is
                // checked against the whole document before it is reported, so a
                // body that is not JSON at all is still answered as one, whatever
                // the reader met first.
                String type = BackendJsonCodecs.source(p.genericJavaType);
                p.local = "body" + i;
                String raw = "raw" + i;
                sb.append(pad).append(type).append(' ').append(p.local).append(" = null;\n");
                sb.append(pad).append("byte[] ").append(raw).append(" = request.borrowBodyBytes();\n");
                sb.append(pad).append("if (").append(raw).append(" != null && ").append(raw)
                  .append(".length > 0) {\n");
                sb.append(pad).append("    ").append(type).append(" target = null;\n");
                sb.append(pad).append("    try {\n");
                sb.append(pad).append("        com.codename1.impl.backend.JsonStream cn1Stream =\n");
                sb.append(pad).append("                new com.codename1.impl.backend.JsonStream(")
                  .append(raw).append(", 0, ").append(raw).append(".length);\n");
                appendIndented(sb, p.codecStream, pad + "        ");
                sb.append(pad).append("        cn1Stream.finish();\n");
                sb.append(pad).append("    } catch (java.io.IOException err) {\n");
                sb.append(pad).append("        return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("                utf8(\"The request body is not valid JSON\"));\n");
                sb.append(pad).append("    } catch (IllegalArgumentException err) {\n");
                sb.append(pad).append("        if (bodyAsValue(request.getBody()) == MALFORMED) {\n");
                sb.append(pad).append("            return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("                    utf8(\"The request body is not valid JSON\"));\n");
                sb.append(pad).append("        }\n");
                sb.append(pad).append("        return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("                utf8(String.valueOf(err.getMessage())));\n");
                sb.append(pad).append("    }\n");
                sb.append(pad).append("    ").append(p.local).append(" = target;\n");
                sb.append(pad).append("}\n");
                continue;
            }
            if (p.codecRead != null) {
                String type = BackendJsonCodecs.source(p.genericJavaType);
                p.local = "body" + i;
                sb.append(pad).append(type).append(' ').append(p.local).append(" = null;\n");
                sb.append(pad).append("if (request.getBody() != null && request.getBody().length() > 0) {\n");
                sb.append(pad).append("    Object parsed = bodyAsValue(request.getBody());\n");
                sb.append(pad).append("    if (parsed == MALFORMED) {\n");
                sb.append(pad).append("        return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("                utf8(\"The request body is not valid JSON\"));\n");
                sb.append(pad).append("    }\n");
                sb.append(pad).append("    ").append(type).append(" target = null;\n");
                // What the codec refuses is the client's mistake -- a string
                // where a number belongs -- and its message says where: a 400,
                // as Spring answers a body Jackson cannot read.
                sb.append(pad).append("    try {\n");
                appendIndented(sb, p.codecRead, pad + "        ");
                sb.append(pad).append("    } catch (IllegalArgumentException err) {\n");
                sb.append(pad).append("        return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("                utf8(String.valueOf(err.getMessage())));\n");
                sb.append(pad).append("    }\n");
                sb.append(pad).append("    ").append(p.local).append(" = target;\n");
                sb.append(pad).append("}\n");
                continue;
            }
            boolean map = "java.util.Map".equals(p.javaType);
            String type = map ? "java.util.Map" : "java.util.List";
            String decoder = map ? "bodyAsMap" : "bodyAsList";
            p.local = "body" + i;
            sb.append(pad).append(type).append(' ').append(p.local).append(" = null;\n");
            sb.append(pad).append("if (request.getBody() != null && request.getBody().length() > 0) {\n");
            sb.append(pad).append("    ").append(p.local).append(" = ").append(decoder)
              .append("(request.getBody());\n");
            sb.append(pad).append("    if (").append(p.local).append(" == null) {\n");
            sb.append(pad).append("        return request.frameworkError(400, \"text/plain; charset=utf-8\",\n");
            sb.append(pad).append("                utf8(\"The request body is not valid JSON\"));\n");
            sb.append(pad).append("    }\n");
            // Declaring List<String> does not make the ELEMENTS strings. The
            // build-time check says the declared element type is one the parser
            // can produce; what it actually produced depends on what the client
            // sent, so "[1]" fills a List<String> with a Long and the handler's
            // first read of it throws -- turning a malformed request into a 500
            // instead of the 400 it is. Checked with instanceof, never a cast:
            // a failed cast does not throw in the packaged runtime at all.
            // Maps as well as lists. A Map<String,String> that receives
            // {"value":1} holds a Long under a String declaration, and the
            // handler's first typed read throws -- the same 500-for-a-400 the
            // list case had, skipped only because the check was written for
            // lists and the map branch went past it.
            emitShapeChecks(sb, pad + "    ", p.local, p.genericJavaType, 0);
            sb.append(pad).append("}\n");
        }
    }

    /**
     * Emits the runtime element checks for one declared container, and for
     * whatever its elements are declared to contain, to whatever depth the
     * declaration goes. Each level is a loop; the innermost is an instanceof.
     *
     * instanceof rather than a cast at every level, because a failed cast does
     * not throw in the packaged runtime -- the wrong object is simply handed on.
     */
    private static void emitShapeChecks(StringBuilder sb, String pad, String expr,
                                       String genericJavaType, int depth) {
        // No depth cutoff. One used to stop emitting below the fifth level while
        // build-time validation accepted the whole shape, so a declaration nested
        // deeper than that was checked partway and the rest reached the handler
        // unverified -- a 500 for what is a 400, at exactly the depth nobody
        // looks. The declaration is finite, so the recursion is too.
        if (genericJavaType != null && genericJavaType.startsWith("java.util.Map<")) {
            String value = mapBodyValueType(genericJavaType);
            if (value != null) {
                String raw = value.indexOf('<') < 0 ? value
                        : value.substring(0, value.indexOf('<'));
                String var = "v" + depth + "$";
                sb.append(pad).append("for (java.util.Iterator it").append(depth)
                  .append("$ = ").append(expr).append(".values().iterator(); it")
                  .append(depth).append("$.hasNext();) {\n");
                sb.append(pad).append("    Object ").append(var).append(" = it")
                  .append(depth).append("$.next();\n");
                sb.append(pad).append("    if (").append(var).append(" != null && !(")
                  .append(var).append(" instanceof ").append(raw).append(")) {\n");
                sb.append(pad).append("        return request.frameworkError(400, "
                        + "\"text/plain; charset=utf-8\",\n");
                sb.append(pad).append("                utf8(")
                  .append(quote("A value of the request body is not a " + raw))
                  .append("));\n");
                sb.append(pad).append("    }\n");
                if (value.indexOf('<') >= 0 && depth < 32) {
                    sb.append(pad).append("    if (").append(var).append(" != null) {\n");
                    emitShapeChecks(sb, pad + "        ", "((" + raw + ")" + var + ")",
                            value, depth + 1);
                    sb.append(pad).append("    }\n");
                }
                sb.append(pad).append("}\n");
            }
            return;
        }
        emitElementChecks(sb, pad, expr, genericJavaType, depth);
    }

    /** A map body's declared value type, when it is one worth asserting. */
    private static String mapBodyValueType(String genericJavaType) {
        int lt = genericJavaType.indexOf('<');
        int end = genericJavaType.lastIndexOf('>');
        if (lt < 0 || end <= lt) {
            return null;
        }
        List<String> args = splitTypeArguments(genericJavaType.substring(lt + 1, end));
        if (args.size() != 2) {
            return null;
        }
        String value = args.get(1);
        String raw = value.indexOf('<') < 0 ? value : value.substring(0, value.indexOf('<'));
        return PARSED_JSON_TYPES.contains(raw) && !"java.lang.Object".equals(raw)
                ? value : null;
    }

    private static void emitElementChecks(StringBuilder sb, String pad, String expr,
                                          String genericJavaType, int depth) {
        String element = bodyElementType(genericJavaType);
        if (element == null) {
            return;                       // nothing declared to check
        }
        String var = "e" + depth + "$";
        String index = "i" + depth + "$";
        sb.append(pad).append("for (int ").append(index).append(" = 0; ").append(index)
          .append(" < ").append(expr).append(".size(); ").append(index).append("++) {\n");
        sb.append(pad).append("    Object ").append(var).append(" = ").append(expr)
          .append(".get(").append(index).append(");\n");
        String raw = element.indexOf('<') < 0 ? element
                : element.substring(0, element.indexOf('<'));
        sb.append(pad).append("    if (").append(var).append(" != null && !(").append(var)
          .append(" instanceof ").append(raw).append(")) {\n");
        sb.append(pad).append("        return request.frameworkError(400, "
                + "\"text/plain; charset=utf-8\",\n");
        sb.append(pad).append("                utf8(")
          .append(quote("An element of the request body is not a " + raw)).append("));\n");
        sb.append(pad).append("    }\n");
        if (element.indexOf('<') >= 0 && depth < 32) {
            sb.append(pad).append("    if (").append(var).append(" != null) {\n");
            emitShapeChecks(sb, pad + "        ", "((" + raw + ")" + var + ")",
                    element, depth + 1);
            sb.append(pad).append("    }\n");
        }
        sb.append(pad).append("}\n");
    }

    /**
     * The element type of a declared List or Set body, when it is one the runtime
     * check can assert -- a type the parser produces, or another container whose
     * own elements can then be checked. Null for a raw container, a wildcard, or
     * anything else, where there is nothing to assert.
     */
    private static String bodyElementType(String genericJavaType) {
        if (genericJavaType == null) {
            return null;
        }
        int lt = genericJavaType.indexOf('<');
        int end = genericJavaType.lastIndexOf('>');
        if (lt < 0 || end <= lt) {
            return null;
        }
        String raw = genericJavaType.substring(0, lt);
        if (!"java.util.List".equals(raw) && !"java.util.Set".equals(raw)
                && !"java.util.Collection".equals(raw)) {
            return null;
        }
        List<String> args = splitTypeArguments(genericJavaType.substring(lt + 1, end));
        if (args.size() != 1) {
            return null;
        }
        String arg = args.get(0);
        // A nested container counts: its own elements are checked one level in.
        String argRaw = arg.indexOf('<') < 0 ? arg : arg.substring(0, arg.indexOf('<'));
        return PARSED_JSON_TYPES.contains(argRaw) && !"java.lang.Object".equals(argRaw)
                ? arg : null;
    }

    /// Whether a parameter is filled from the security layer rather than read
    /// out of the request: who is signed in, their principal, or the CSRF token.
    private static boolean isMvcKind(String kind) {
        return "FORM".equals(kind) || "MODEL".equals(kind) || "ERRORS".equals(kind);
    }

    private static boolean isSecurityKind(String kind) {
        return "AUTHENTICATION".equals(kind) || "PRINCIPAL".equals(kind) || "CSRF".equals(kind);
    }

    private static String argumentExpression(Param p) {
        if ("MODEL".equals(p.kind)) return "cn1Model";
        if ("FORM".equals(p.kind) || "ERRORS".equals(p.kind)) return p.local;
        if ("REQUEST".equals(p.kind)) {
            return "request";
        }
        if ("AUTHENTICATION".equals(p.kind)) {
            return SECURITY_SUPPORT + ".authentication()";
        }
        if ("CSRF".equals(p.kind)) {
            return SECURITY_SUPPORT + ".csrfToken(request)";
        }
        if ("PRINCIPAL".equals(p.kind)) {
            // Tested, never merely cast: a principal of another type -- the
            // anonymous one is a String -- is null to this handler. A failed cast
            // does not throw on the translated runtime; it hands over the wrong
            // object, whose fields are then read as the declared type's.
            String type = p.javaType.replace('$', '.');
            return "(cn1Principal instanceof " + type + " ? (" + type + ") cn1Principal : null)";
        }
        String raw;
        if ("PATH".equals(p.kind)) {
            raw = "bound[" + p.variableIndex + "]";
        } else if ("QUERY".equals(p.kind) && isMultiValue(p.javaType)) {
            String all = "com.codename1.impl.backend.Wiring.springValues(request.params("
                    + quote(p.name) + "))";
            if (p.defaultValue != null && p.defaultValue.length() > 0) {
                all = "(" + all + ".isEmpty() ? java.util.Collections.singletonList("
                        + quote(p.defaultValue) + ") : " + all + ")";
                return "java.util.List".equals(p.javaType) ? all
                        : all + ".toArray(new String[0])";
            }
            if (p.explicitDefault) {
                // defaultValue = "": Spring converts the empty default to an empty list.
                all = "(" + all + ".isEmpty() ? java.util.Collections.<String>emptyList() : " + all + ")";
                return "java.util.List".equals(p.javaType) ? all
                        : all + ".toArray(new String[0])";
            }
            // Absent with no default binds null, as Spring does; a required
            // one never gets here (it is refused as missing first).
            return "com.codename1.impl.backend.Wiring.springValuesOrNull(" + all
                    + ("java.util.List".equals(p.javaType) ? ")" : ", true)");
        } else if ("QUERY".equals(p.kind)) {
            raw = "request.param(" + quote(p.name) + ")";
        } else if ("HEADER".equals(p.kind)) {
            raw = "request.getHeader(" + quote(p.name) + ")";
        } else if ("PART".equals(p.kind)) {
            String part = "request.getPart(" + quote(p.name) + ")";
            if ("byte[]".equals(p.javaType)) {
                return "partBytes(" + part + ")";
            }
            if ("java.lang.String".equals(p.javaType)) {
                return "partText(" + part + ")";
            }
            return part;
        } else {
            return bodyExpression(p);
        }
        if (p.explicitDefault && p.defaultValue.length() == 0
                && "java.lang.String".equals(p.javaType)) {
            // defaultValue = "" on a String: an omitted value binds "", not null.
            return "orDefault(" + raw + ", \"\")";
        }
        return convert(p.javaType, raw, p.defaultValue);
    }

    private static String bodyExpression(Param p) {
        if ("java.lang.String".equals(p.javaType)) {
            return "request.getBody()";
        }
        if ("byte[]".equals(p.javaType)) {
            return "request.getBodyBytes()";
        }
        if (p.local != null) {
            return p.local;
        }
        if ("java.util.Map".equals(p.javaType)) {
            return "bodyAsMap(request.getBody())";
        }
        return "bodyAsList(request.getBody())";
    }

    /**
     * Converts a raw request value to the parameter's type.
     *
     * An absent value takes the annotation's default rather than throwing, which is
     * what Spring does and what a caller expects from `defaultValue`.
     */
    private static String convert(String javaType, String raw, String defaultValue) {
        String fallback = defaultValue == null ? "" : defaultValue;
        String primitive = unboxed(javaType);
        if (!primitive.equals(javaType)) {
            // A wrapper is null when the request omits the value OR sends it
            // empty (?limit=) and there is no default, as Spring's converters
            // bind it; a blank value still fails to parse, as there.
            String value = javaType.replace("java.lang.", "") + ".valueOf("
                    + convert(primitive, raw, defaultValue) + ")";
            return fallback.length() > 0 ? value
                    : "(" + raw + " == null || " + raw + ".length() == 0 ? null : " + value + ")";
        }
        if ("java.lang.String".equals(javaType)) {
            return fallback.length() == 0 ? raw
                    : "orDefault(" + raw + ", " + quote(fallback) + ")";
        }
        String zero = "boolean".equals(javaType) ? "false" : "0";
        String literalDefault = fallback.length() == 0 ? zero
                : "to" + capitalize(javaType) + "(" + quote(fallback) + ", " + zero + ")";
        return "to" + capitalize(javaType) + "(" + raw + ", " + literalDefault + ")";
    }

    private static String capitalize(String javaType) {
        return Character.toUpperCase(javaType.charAt(0)) + javaType.substring(1);
    }

    /**
     * The helpers every router shares. Emitted into each router rather than into a
     * runtime class so that a module with no controllers links none of it, and so
     * the dead-code pass can drop whichever ones this controller never calls.
     */
    /// Each line of `code` with `pad` in front of it.
    private static void appendIndented(StringBuilder sb, String code, String pad) {
        int start = 0;
        while (start < code.length()) {
            int end = code.indexOf('\n', start);
            if (end < 0) {
                end = code.length();
            }
            sb.append(pad).append(code, start, end).append('\n');
            start = end + 1;
        }
    }

    /// True exactly when emitRoute answers through CN1_ENCODER<index>: the same
    /// tests in the same order as its branches, so the field and its one use
    /// cannot disagree.
    private static boolean usesEncoder(Route route) {
        return !route.view && !"void".equals(route.returnJavaType)
                && !isResponseType(route.returnJavaType)
                && !"java.lang.String".equals(route.returnJavaType)
                && route.codecWrite != null;
    }

    /// The route's codec as a static `Json.Encoder`. It used to be an anonymous
    /// Writable built around the result on every request: one object per
    /// response, which with the result itself was all a small JSON route
    /// allocated. The encoder is handed the value instead, so it is made once.
    private static void emitEncoder(StringBuilder sb, Route route, int index) {
        String type = BackendJsonCodecs.source(route.returnJavaType);
        sb.append("    private static final com.codename1.backend.Json.Encoder CN1_ENCODER")
          .append(index).append(" =\n");
        sb.append("            new com.codename1.backend.Json.Encoder() {\n");
        sb.append("        @SuppressWarnings(\"unchecked\")\n");
        sb.append("        public void write(Object cn1Value, com.codename1.backend.ByteSink out) {\n");
        sb.append("            final ").append(type).append(" result = (").append(type)
          .append(") cn1Value;\n");
        appendIndented(sb, route.codecWrite, "            ");
        sb.append("        }\n    };\n\n");
    }

    private static void emitRouterHelpers(StringBuilder sb) {
        sb.append("    private static final byte[] EMPTY = new byte[0];\n\n");
        // The multipart helpers. Unused ones go with the dead-code pass.
        sb.append("    private static boolean partsWellFormed(com.codename1.backend.HttpServer.Request request) {\n");
        sb.append("        try {\n");
        sb.append("            request.getParts();\n");
        sb.append("            return true;\n");
        sb.append("        } catch (IllegalArgumentException malformed) {\n");
        sb.append("            return false;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static boolean partIsText(com.codename1.backend.HttpServer.Part part) {\n");
        sb.append("        try {\n");
        sb.append("            return part == null || part.getText() != null;\n");
        sb.append("        } catch (IllegalStateException binary) {\n");
        sb.append("            return false;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static boolean bodyIsText(com.codename1.backend.HttpServer.Request request) {\n");
        // isBodyText(), not getBody(): the question is whether the bytes are
        // UTF-8, and getBody() answered it by building a String of the whole body
        // that a codec binding, which reads the bytes, then never looked at.
        sb.append("        try {\n");
        sb.append("            return request.isBodyText();\n");
        sb.append("        } catch (IllegalStateException binary) {\n");
        sb.append("            return false;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static String paramProblem(com.codename1.backend.HttpServer.Request request, "
                + "String name) {\n");
        sb.append("        try {\n");
        sb.append("            request.param(name);\n");
        sb.append("            return null;\n");
        sb.append("        } catch (IllegalArgumentException malformed) {\n");
        sb.append("            return \"The multipart body is malformed\";\n");
        sb.append("        } catch (IllegalStateException binary) {\n");
        sb.append("            return \"The parameter \" + name + \" is not UTF-8 text\";\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static byte[] partBytes(com.codename1.backend.HttpServer.Part part) {\n");
        sb.append("        return part == null ? null : part.getBytes();\n");
        sb.append("    }\n\n");
        sb.append("    private static String partText(com.codename1.backend.HttpServer.Part part) {\n");
        sb.append("        return part == null ? null : part.getText();\n");
        sb.append("    }\n\n");
        sb.append("    /**\n");
        sb.append("     * Binds the path variables, or returns null when the rest of the path is\n");
        sb.append("     * not this route after all. `after[i]` is the literal that follows\n");
        sb.append("     * variable i, empty when the variable runs to the end.\n");
        sb.append("     *\n");
        sb.append("     * <p>A route is the wildcard pattern *L1*L2..*Ln, with the last literal\n");
        sb.append("     * anchored at the end of the path, so it is matched in ONE PASS: the\n");
        sb.append("     * trailing literal has to be a suffix, and every literal before it is\n");
        sb.append("     * taken at its first occurrence. Taking the first never loses a match\n");
        sb.append("     * that a later occurrence would have found, because an earlier literal\n");
        sb.append("     * leaves strictly more of the path for the ones after it -- and a value\n");
        sb.append("     * that has already crossed a `/` cannot be rescued by moving the literal\n");
        sb.append("     * right, which only lengthens it.\n");
        sb.append("     *\n");
        sb.append("     * <p>It used to recurse, trying every placement of every literal. With\n");
        sb.append("     * three variables in one segment (/r/{a}x{b}x{c}Z) that explored every\n");
        sb.append("     * pairing of separators, so a path of x characters with no final Z cost\n");
        sb.append("     * the square of its length, and one degree worse for every variable after\n");
        sb.append("     * that -- as much CPU as an unauthenticated client cared to ask for, up\n");
        sb.append("     * to the server's header limit. The same path now fails on the suffix\n");
        sb.append("     * check, before anything is searched at all.\n");
        sb.append("     */\n");
        sb.append("    private static String[] bindPath(String rest, String[] after, boolean greedyLast,\n            boolean emptyLast, boolean slashed) {\n");
        sb.append("        int last = after.length - 1;\n");
        sb.append("        int end = rest.length();\n");
        sb.append("        if (after[last].length() > 0) {\n");
        sb.append("            if (!rest.endsWith(after[last])) {\n");
        sb.append("                return null;\n");
        sb.append("            }\n");
        sb.append("            end -= after[last].length();\n");
        sb.append("        }\n");
        sb.append("        int[] bounds = new int[after.length * 2];\n");
        sb.append("        int pos = 0;\n");
        sb.append("        for (int i = 0 ; i < last ; i++) {\n");
        sb.append("            String literal = after[i];\n");
        sb.append("            if (literal.length() == 0) {\n");
        sb.append("                // Only the last variable may run to the end of the path.\n");
        sb.append("                return null;\n");
        sb.append("            }\n");
        sb.append("            // From pos + 1, because a variable's value is never empty.\n");
        sb.append("            int at = rest.indexOf(literal, pos + 1);\n");
        sb.append("            if (at < 0 || at + literal.length() > end) {\n");
        sb.append("                return null;\n");
        sb.append("            }\n");
        sb.append("            if (crossesASlash(rest, pos, at)) {\n");
        sb.append("                return null;\n");
        sb.append("            }\n");
        sb.append("            bounds[i * 2] = pos;\n");
        sb.append("            bounds[i * 2 + 1] = at;\n");
        sb.append("            pos = at + literal.length();\n");
        sb.append("        }\n");
        sb.append("        // A catch-all ({path:.+}) is the one value allowed to span segments.\n");
        sb.append("        // {name:.*} and {*name} also take nothing at all: /static/ binds \"\".\n");
        sb.append("        if ((pos >= end && !(emptyLast && pos == end))\n");
        sb.append("                || (!greedyLast && crossesASlash(rest, pos, end))) {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("        // A trailing /** begins at a segment: /w/** never takes /wx.\n");
        sb.append("        if (slashed && pos < end && rest.charAt(pos) != '/') {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("        bounds[last * 2] = pos;\n");
        sb.append("        bounds[last * 2 + 1] = end;\n");
        sb.append("        // Decoded once the route has matched, and not while searching: a\n");
        sb.append("        // placement that did not pan out used to percent-decode its value\n");
        sb.append("        // anyway, so every candidate cost a copy of the path.\n");
        sb.append("        String[] out = new String[after.length];\n");
        sb.append("        for (int i = 0 ; i < out.length ; i++) {\n");
        sb.append("            out[i] = decode(rest.substring(bounds[i * 2], bounds[i * 2 + 1]));\n");
        sb.append("        }\n");
        sb.append("        return out;\n");
        sb.append("    }\n\n");

        sb.append("    /**\n");
        sb.append("     * Whether the value at [from, to) spans a path separator.\n");
        sb.append("     *\n");
        sb.append("     * A variable is one segment. Without this, /notes/{id} would match\n");
        sb.append("     * /notes/1/2 and hand the method \"1/2\" as the id. The String overload\n");
        sb.append("     * and not indexOf(char, int): vm/JavaAPI has no indexOf(int, int), so the\n");
        sb.append("     * char form compiles here and fails to link in a translated build.\n");
        sb.append("     */\n");
        sb.append("    private static boolean crossesASlash(String rest, int from, int to) {\n");
        sb.append("        int at = rest.indexOf(\"/\", from);\n");
        sb.append("        return at >= 0 && at < to;\n");
        sb.append("    }\n\n");

        sb.append("    /**\n");
        sb.append("     * Percent-decodes one path segment. The octets are gathered and decoded\n");
        sb.append("     * as a run: an escape carries one byte of UTF-8, and decoding them one\n");
        sb.append("     * at a time turns every non-ASCII value into mojibake.\n");
        sb.append("     *\n");
        sb.append("     * <p>EVERY character here is an octet, escaped or not. The request line\n");
        sb.append("     * arrives as bytes and each one becomes a char, so a path may carry raw\n");
        sb.append("     * UTF-8 with no escape in it anywhere: an accented letter sent as its\n");
        sb.append("     * two octets is two characters here. Returning early when there is no\n");
        sb.append("     * '%' handed those to the method unchanged, so the percent-encoded and\n");
        sb.append("     * raw spellings of the SAME request produced different strings.\n");
        sb.append("     */\n");
        sb.append("    private static String decode(String value) {\n");
        sb.append("        byte[] out = new byte[value.length()];\n");
        sb.append("        int length = 0;\n");
        sb.append("        for (int i = 0 ; i < value.length() ; i++) {\n");
        sb.append("            char c = value.charAt(i);\n");
        sb.append("            if (c == '%' && i + 2 < value.length()) {\n");
        sb.append("                int hi = hex(value.charAt(i + 1));\n");
        sb.append("                int lo = hex(value.charAt(i + 2));\n");
        sb.append("                if (hi >= 0 && lo >= 0) {\n");
        sb.append("                    out[length++] = (byte)((hi << 4) | lo);\n");
        sb.append("                    i += 2;\n");
        sb.append("                    continue;\n");
        sb.append("                }\n");
        sb.append("            }\n");
        sb.append("            out[length++] = (byte)c;\n");
        sb.append("        }\n");
        sb.append("        try {\n");
        sb.append("            return new String(out, 0, length, \"UTF-8\");\n");
        sb.append("        } catch (java.io.UnsupportedEncodingException err) {\n");
        sb.append("            return new String(out, 0, length);\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    /**\n");
        sb.append("     * Every % in a target must introduce two hex digits.\n");
        sb.append("     *\n");
        sb.append("     * A malformed escape used to decode as literal text, so /users/%ZZ\n");
        sb.append("     * reached the handler as those four characters -- and /users/%252F,\n");
        sb.append("     * a correctly escaped %2F, arrived as whatever a raw %2F would.\n");
        sb.append("     * Aliasing like that is how a check in front of a handler is passed\n");
        sb.append("     * by one spelling and defeated by another.\n");
        sb.append("     */\n");
        sb.append("    private static boolean wellFormedEscapes(String value) {\n");
        sb.append("        if (value == null) { return true; }\n");
        sb.append("        for (int i = 0 ; i < value.length() ; i++) {\n");
        sb.append("            if (value.charAt(i) != '%') { continue; }\n");
        sb.append("            if (i + 2 >= value.length()) { return false; }\n");
        sb.append("            if (hex(value.charAt(i + 1)) < 0 || hex(value.charAt(i + 2)) < 0) {\n");
        sb.append("                return false;\n");
        sb.append("            }\n");
        sb.append("            i += 2;\n");
        sb.append("        }\n");
        sb.append("        return true;\n");
        sb.append("    }\n\n");
        sb.append("    /**\n");
        sb.append("     * Whether the target's octets, escaped AND raw, are well-formed UTF-8.\n");
        sb.append("     *\n");
        sb.append("     * Gathered into ONE buffer, because a character may be spelled half one\n");
        sb.append("     * way and half the other: a raw 0xC3 followed by %A9 is a perfectly good\n");
        sb.append("     * e-acute, and decode() below and the server both read it as one. Checking\n");
        sb.append("     * each escape RUN on its own saw %A9 alone, called it a stray continuation\n");
        sb.append("     * byte, and answered 400 for a target this router's own decoder accepts.\n");
        sb.append("     *\n");
        sb.append("     * Two hex digits is not enough: %C3%28 is a truncated two-byte\n");
        sb.append("     * sequence, and new String(_, \"UTF-8\") replaces it with U+FFFD\n");
        sb.append("     * rather than failing -- so the handler saw the same text as the\n");
        sb.append("     * valid spelling %EF%BF%BD%28. One value, two spellings, which is\n");
        sb.append("     * how a check in front of a handler is passed by one and defeated\n");
        sb.append("     * by the other. RFC 3629, so an overlong form, a surrogate half and\n");
        sb.append("     * anything above U+10FFFF are refused too.\n");
        sb.append("     */\n");
        sb.append("    private static boolean targetIsUtf8(String value) {\n");
        sb.append("        if (value == null) { return true; }\n");
        sb.append("        byte[] octets = new byte[value.length()];\n");
        sb.append("        int len = 0;\n");
        sb.append("        for (int i = 0 ; i < value.length() ; i++) {\n");
        sb.append("            char c = value.charAt(i);\n");
        sb.append("            if (c == '%' && i + 2 < value.length()) {\n");
        sb.append("                octets[len++] = (byte)((hex(value.charAt(i + 1)) << 4)\n");
        sb.append("                        | hex(value.charAt(i + 2)));\n");
        sb.append("                i += 2;\n");
        sb.append("                continue;\n");
        sb.append("            }\n");
        sb.append("            if (c > 0xff) { return false; }\n");
        sb.append("            octets[len++] = (byte)c;\n");
        sb.append("        }\n");
        sb.append("        return utf8Run(octets, len);\n");
        sb.append("    }\n\n");
        sb.append("    private static boolean utf8Run(byte[] b, int length) {\n");
        sb.append("        int at = 0;\n");
        sb.append("        while (at < length) {\n");
        sb.append("            int first = b[at] & 0xff;\n");
        sb.append("            int more;\n");
        sb.append("            int low;\n");
        sb.append("            int high;\n");
        sb.append("            if (first < 0x80) { at++; continue; }\n");
        sb.append("            else if (first >= 0xc2 && first <= 0xdf) { more = 1; low = 0x80; high = 0xbf; }\n");
        sb.append("            else if (first == 0xe0) { more = 2; low = 0xa0; high = 0xbf; }\n");
        sb.append("            else if (first >= 0xe1 && first <= 0xec) { more = 2; low = 0x80; high = 0xbf; }\n");
        sb.append("            else if (first == 0xed) { more = 2; low = 0x80; high = 0x9f; }\n");
        sb.append("            else if (first == 0xee || first == 0xef) { more = 2; low = 0x80; high = 0xbf; }\n");
        sb.append("            else if (first == 0xf0) { more = 3; low = 0x90; high = 0xbf; }\n");
        sb.append("            else if (first >= 0xf1 && first <= 0xf3) { more = 3; low = 0x80; high = 0xbf; }\n");
        sb.append("            else if (first == 0xf4) { more = 3; low = 0x80; high = 0x8f; }\n");
        sb.append("            else { return false; }\n");
        sb.append("            if (at + more >= length) { return false; }\n");
        sb.append("            int second = b[at + 1] & 0xff;\n");
        sb.append("            if (second < low || second > high) { return false; }\n");
        sb.append("            for (int k = 2 ; k <= more ; k++) {\n");
        sb.append("                int next = b[at + k] & 0xff;\n");
        sb.append("                if (next < 0x80 || next > 0xbf) { return false; }\n");
        sb.append("            }\n");
        sb.append("            at += more + 1;\n");
        sb.append("        }\n");
        sb.append("        return true;\n");
        sb.append("    }\n\n");
        sb.append("    private static int hex(char c) {\n");
        sb.append("        if (c >= '0' && c <= '9') { return c - '0'; }\n");
        sb.append("        if (c >= 'a' && c <= 'f') { return c - 'a' + 10; }\n");
        sb.append("        if (c >= 'A' && c <= 'F') { return c - 'A' + 10; }\n");
        sb.append("        return -1;\n");
        sb.append("    }\n\n");

        sb.append("    private static byte[] utf8(String value) {\n");
        sb.append("        try {\n");
        sb.append("            return value.getBytes(\"UTF-8\");\n");
        sb.append("        } catch (java.io.UnsupportedEncodingException err) {\n");
        sb.append("            return value.getBytes();\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static String orDefault(String value, String fallback) {\n");
        sb.append("        return value == null ? fallback : value;\n");
        sb.append("    }\n\n");

        // The numeric binders. A malformed value takes the default rather than
        // failing the request: a query string is user input, and 400 for "?page=x"
        // is a choice the handler should get to make.
        String[][] numeric = {
            {"Int", "int", "Integer.parseInt"},
            {"Long", "long", "Long.parseLong"},
            {"Double", "double", "Double.parseDouble"},
            {"Float", "float", "Float.parseFloat"},
            {"Short", "short", "Short.parseShort"},
            {"Byte", "byte", "Byte.parseByte"},
        };
        for (int i = 0; i < numeric.length; i++) {
            sb.append("    private static ").append(numeric[i][1]).append(" to")
              .append(numeric[i][0]).append("(String value, ").append(numeric[i][1])
              .append(" fallback) {\n");
            sb.append("        if (value == null || value.length() == 0) {\n");
            sb.append("            return fallback;\n");
            sb.append("        }\n");
            sb.append("        try {\n");
            sb.append("            return ").append(numeric[i][2]).append("(value.trim());\n");
            sb.append("        } catch (NumberFormatException err) {\n");
            sb.append("            return fallback;\n");
            sb.append("        }\n");
            sb.append("    }\n\n");
            // The companion the guard uses. to<Type> answers the fallback for a
            // value that is absent AND for one that is malformed, which is exactly
            // the distinction a caller needs to make: defaultValue is documented as
            // "used when the request omits it", and "zz" is not an omission.
            sb.append("    private static boolean parses").append(numeric[i][0])
              .append("(String value) {\n");
            // ABSENT is fine; present and EMPTY is not. "?count=" is a parameter
            // the client sent, and param() distinguishes it from one that was
            // omitted -- so treating the two alike let an empty value take the
            // default or zero and call the handler with a number nobody sent,
            // which is the same defect as accepting "zz". A default is documented
            // as "used when the request omits it", and this is not an omission.
            sb.append("        if (value == null) {\n");
            sb.append("            return true;\n");
            sb.append("        }\n");
            sb.append("        if (value.length() == 0) {\n");
            sb.append("            return false;\n");
            sb.append("        }\n");
            sb.append("        try {\n");
            if ("Double".equals(numeric[i][0])) {
                // parseDouble does not fail on a value too large for a double
                // either: 1e999 comes back as infinity. The handler then runs on
                // an infinite amount, and if it is written back out Json turns it
                // into null, so the client is answered with neither its value nor
                // an error. Float was fixed for this and Double left, which is the
                // same defect one type over.
                sb.append("            double asDouble = Double.parseDouble(value.trim());\n");
                sb.append("            return !Double.isInfinite(asDouble)"
                        + " || value.trim().indexOf(\"Infinity\") >= 0;\n");
            } else if ("Float".equals(numeric[i][0])) {
                // Float.parseFloat does not FAIL on a value too large for a
                // float: it answers infinity, so 1e100 passed this guard and the
                // handler ran on a number the client never sent. Every other
                // width throws. An input that really spells an infinity is still
                // accepted, which is what parseFloat means by it.
                // The SPELLING decides whether an infinity was meant, not the
                // parsed value: Double.parseDouble("1e999") is itself infinite,
                // so testing the parsed double declared every double-overflowing
                // value to be a deliberate infinity and handed it on. The double
                // guard above already tests the text; these two now agree.
                sb.append("            double asDouble = Double.parseDouble(value.trim());\n");
                sb.append("            return !Float.isInfinite((float)asDouble)"
                        + " || value.trim().indexOf(\"Infinity\") >= 0;\n");
            } else {
                sb.append("            ").append(numeric[i][2]).append("(value.trim());\n");
                sb.append("            return true;\n");
            }
            sb.append("        } catch (NumberFormatException err) {\n");
            sb.append("            return false;\n");
            sb.append("        }\n");
            sb.append("    }\n\n");
        }
        sb.append("    private static boolean toBoolean(String value, boolean fallback) {\n");
        sb.append("        if (value == null || value.length() == 0) {\n");
        sb.append("            return fallback;\n");
        sb.append("        }\n");
        sb.append("        // Case folding a token with toLowerCase() is locale sensitive and\n");
        sb.append("        // wrong on a Turkish device; equalsIgnoreCase is not.\n");
        sb.append("        return value.equalsIgnoreCase(\"true\") || value.equals(\"1\")\n");
        sb.append("                || value.equalsIgnoreCase(\"yes\") || value.equalsIgnoreCase(\"on\");\n");
        sb.append("    }\n\n");

        // toBoolean answers false for everything it does not recognise, so
        // "?enabled=treu" reached the handler as an explicit false and neither
        // side could tell -- while the same typo in a numeric binding is a 400.
        // The permissive spellings stay; what is refused is a value that is
        // neither true nor false in any of them. The @RestClient half refuses
        // its own malformed booleans, and the two generators disagreeing about
        // the same request is its own bug.
        // Empty is not false, for the reason the numeric guards already give:
        // "?enabled=" is a parameter the client SENT, and binding it to false
        // hands the controller a decision nobody made. Only an absent value
        // takes the default.
        sb.append("    private static boolean parsesBoolean(String value) {\n");
        sb.append("        if (value == null) {\n");
        sb.append("            return true;\n");
        sb.append("        }\n");
        sb.append("        if (value.length() == 0) {\n");
        sb.append("            return false;\n");
        sb.append("        }\n");
        sb.append("        return value.equalsIgnoreCase(\"true\") || value.equals(\"1\")\n");
        sb.append("                || value.equalsIgnoreCase(\"yes\") || value.equalsIgnoreCase(\"on\")\n");
        sb.append("                || value.equalsIgnoreCase(\"false\") || value.equals(\"0\")\n");
        sb.append("                || value.equalsIgnoreCase(\"no\") || value.equalsIgnoreCase(\"off\");\n");
        sb.append("    }\n\n");

        // A body that does not parse, told apart from one that parsed to null.
        sb.append("    private static final Object MALFORMED = new Object();\n\n");
        sb.append("    private static Object bodyAsValue(String body) {\n");
        sb.append("        try {\n");
        sb.append("            return com.codename1.backend.Json.parse(body);\n");
        sb.append("        } catch (java.io.IOException err) {\n");
        sb.append("            return MALFORMED;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static java.util.Map bodyAsMap(String body) {\n");
        sb.append("        if (body == null || body.length() == 0) {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("        try {\n");
        sb.append("            return com.codename1.backend.Json.parseObject(body);\n");
        sb.append("        } catch (java.io.IOException err) {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static java.util.List bodyAsList(String body) {\n");
        sb.append("        if (body == null || body.length() == 0) {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("        try {\n");
        sb.append("            Object parsed = com.codename1.backend.Json.parse(body);\n");
        sb.append("            // Never a cast: ParparVM's CHECKCAST is unchecked, so a wrong\n");
        sb.append("            // one reads the next instruction's fields out of the wrong\n");
        sb.append("            // object instead of throwing.\n");
        sb.append("            return parsed instanceof java.util.List ? (java.util.List)parsed : null;\n");
        sb.append("        } catch (java.io.IOException err) {\n");
        sb.append("            return null;\n");
        sb.append("        }\n");
        sb.append("    }\n");
    }

    /**
     * The `main` the developer no longer writes.
     *
     * This is the half of the old API that was an implementation detail wearing a
     * user's clothes: every server opened with the same twenty lines -- read PORT,
     * start, install a shutdown handler, await termination -- and getting any of
     * them wrong produced a server that leaked connections on SIGTERM or exited
     * silently the moment main returned. Generating it means the controller is the
     * only thing anyone writes, and the lifecycle is the same in every project.
     */
    /**
     * Package-visible so a test can read what this emits. The generated source is
     * compiled straight to classes and never written anywhere a test could open,
     * and the alternative -- running main() -- starts a server.
     */
    String generateBootstrap(String packageName) {
        StringBuilder sb = new StringBuilder();
        if (packageName.length() > 0) {
            sb.append("package ").append(packageName).append(";\n\n");
        }
        sb.append("// Generated from the @RestController classes in this module. Do not edit.\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("public final class BackendApplication {\n\n");
        sb.append("    private BackendApplication() {\n    }\n\n");
        // The command line first. With no arguments -- how every backend has
        // always been started -- it is the server, untouched. With arguments
        // it goes to the module's @Command classes, the server being their
        // "serve" sibling; a module with no commands still answers --help and
        // otherwise starts the server whatever it was passed, as it always did.
        String appName = cliName != null ? cliName : "server";
        // Kept for the runners, which Spring Boot hands the whole command line.
        sb.append("    private static String[] cn1Args = new String[0];\n\n");
        sb.append("    public static void main(String[] args) throws Exception {\n");
        sb.append("        cn1Args = args == null ? new String[0] : args;\n");
        sb.append("        int code = com.codename1.cli.CommandLine.serve(")
          .append(quote(appName)).append(", ")
          .append(cliApplication != null ? cliApplication + ".commands()" : "null")
          .append(", new Cn1Server(), args);\n");
        sb.append("        if (code != com.codename1.cli.CommandLine.SERVED) {\n");
        sb.append("            System.out.flush();\n");
        sb.append("            System.err.flush();\n");
        sb.append("            System.exit(code);\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static final class Cn1Server implements "
                + "com.codename1.cli.CommandLine.Server {\n");
        sb.append("        public void serve() throws Exception {\n");
        sb.append("            cn1Serve();\n");
        sb.append("        }\n");
        sb.append("    }\n\n");
        sb.append("    private static void cn1Serve() throws Exception {\n");
        if (daos) {
            // The generated daos are reachable from here and from nowhere else.
            // The translator drops a class nothing references, so this line is
            // what keeps them in the binary as well as what registers them.
            sb.append("        new ").append(OrmAnnotationProcessor.BACKEND_BOOTSTRAP_BINARY)
              .append("();\n");
        }
        // Everything a server used to open with -- read the port, start, install
        // a shutdown handler, drain on SIGTERM, wait -- is inside run(). What is
        // left here is the part that differs between one server and the next,
        // and even that lives in the generated BackendWiring: every bean, built
        // and injected by straight-line code.
        // The builder's public calls first; the build's own -- compiled settings,
        // the management and MCP endpoints, the wiring -- go through the
        // runtime's internal access, so none of them is public API.
        sb.append("        com.codename1.impl.backend.BackendAccess cn1Access =\n")
          .append("                com.codename1.impl.backend.BackendAccess.get();\n");
        if (virtualThreadStack > 0) {
            // Before the builder exists, so before any server can start: the
            // runtime reads the size when it creates a connection's thread.
            sb.append("        com.codename1.backend.HttpServer.requireVirtualThreadStack(")
              .append(virtualThreadStack).append(");\n");
        }
        sb.append("        com.codename1.backend.Backend.Builder cn1Builder = "
                + "com.codename1.backend.Backend.builder().arguments(cn1Args)");
        if (telemetry) {
            // The ONLY references to the OTLP exporters anywhere in the program,
            // which is what keeps them out of a binary that does not ask for
            // them: the translator drops what nothing reaches.
            String name = telemetryServiceName == null || telemetryServiceName.length() == 0
                    ? "null" : quote(telemetryServiceName);
            sb.append("\n                .tracing(new com.codename1.backend.otel.OtlpTracer(")
              .append(name).append("))");
            sb.append("\n                .metrics(new com.codename1.backend.otel.OtlpMetricExporter(")
              .append(name).append("))");
        }
        boolean securitySchema = settings != null && settings.securitySchema;
        if ((beans != null && beans.needsDatabase) || securitySchema) {
            // A bean that declares a DataSource, an EntityManager or a Session
            // needs a database, and this is where the build says so: the builder
            // opens one for a server that has no entities either, which is how a
            // development profile's in-memory default reaches a bean that asked
            // only for the pool.
            sb.append("\n                .requiresDataSource()");
        }
        sb.append(";\n");
        if (settings != null && !settings.values.isEmpty()) {
            // application.properties, as the bottom layer of the configuration.
            sb.append("        cn1Access.compiledSettings(cn1Builder, new String[] {");
            List<String> flat = settings.flat();
            for (int i = 0; i < flat.size(); i++) {
                sb.append(i == 0 ? "" : ", ").append(quote(flat.get(i)));
            }
            sb.append("});\n");
        }
        if (securitySchema) {
            // cn1.security.schema.enabled=true, read here at build time because
            // this is the only place that can act on it without every server
            // carrying the schema: the ONLY reference to it, made for a build
            // that asked. Registered before the server starts, so the tables
            // exist before the application's own migrations and its beans.
            sb.append("        com.codename1.backend.Migrations.register(")
              .append("com.codename1.backend.security.SecuritySchema.migrations());\n");
        }
        if (beans != null && beans.hasSecurityChains()) {
            // The ONLY call that names the security layer, made for a build with
            // a SecurityFilterChain bean. A server without one has none of the
            // layer's code -- the translator drops the builder method nothing
            // calls -- and pays one null check per request for its absence.
            sb.append("        cn1Access.security(cn1Builder);\n");
        }
        if (openApiHolder != null) {
            // The ONLY reference to the OpenAPI document and its handler, made for
            // a build that asked: a packaged server that did not has neither.
            sb.append("        cn1Access.openApi(cn1Builder, ").append(openApiHolder)
              .append(".document());\n");
        }
        if (settings != null && settings.corsProxy) {
            // The ONLY call that names the CORS proxy, so a server that did not
            // ask for it links none of it.
            sb.append("        cn1Access.corsProxy(cn1Builder);\n");
        }
        if (devTools || (settings != null && settings.management)) {
            // The ONLY call that names the management endpoints, so a packaged
            // server that did not ask for them has none of their code: the
            // translator drops the builder method nothing calls, and the classes
            // only it named go with it.
            sb.append("        cn1Access.management(cn1Builder);\n");
        }
        boolean tools = beans != null && beans.hasTools();
        if (devTools || tools || (settings != null && settings.mcp)) {
            // The development tools are named only in a development build, so a
            // packaged server has none of their code.
            sb.append("        cn1Access.mcp(cn1Builder, ").append(devTools
                    ? "new com.codename1.impl.backend.mcp.DevTools()" : "null").append(");\n");
            if (telemetryServiceName != null && telemetryServiceName.length() > 0) {
                sb.append("        cn1Access.serviceName(cn1Builder, ")
                  .append(quote(telemetryServiceName)).append(");\n");
            }
        }
        if (codecs != null && codecs.hasRegistry()) {
            // The ONLY reference to the registry: Json.read(body, Release.class)
            // reaches the application's codecs through it, and nothing else does.
            sb.append("        com.codename1.impl.backend.JsonCodec.install(new ")
              .append(BackendJsonCodecs.REGISTRY).append("());\n");
        }
        sb.append("        cn1Access.application(cn1Builder, new ")
          .append(qualify(packageName, BackendWiringWriter.CLASS_NAME)).append("());\n");
        sb.append("        cn1Builder.run();\n");
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    /// The class, in the entry point's package, that holds the OpenAPI document.
    static final String OPENAPI_CLASS = "Cn1OpenApiDocument";
    /// The class-path resource the OpenAPI document is also written to.
    static final String OPENAPI_RESOURCE = "META-INF/cn1/openapi.json";
    /// Set by [#finish] when the entry point serves the document.
    private String openApiHolder;

    /// The OpenAPI document of every route, as JSON.
    String openApiDocument(ProcessorContext ctx) {
        List<OpenApiWriter.Operation> ops = new ArrayList<OpenApiWriter.Operation>();
        // A tag per controller, by simple name unless two controllers share one.
        Map<String, Integer> simpleNames = new HashMap<String, Integer>();
        for (Controller c : controllers.values()) {
            Integer n = simpleNames.get(c.simpleName);
            simpleNames.put(c.simpleName, n == null ? 1 : n + 1);
        }
        for (Controller c : controllers.values()) {
            String tag = simpleNames.get(c.simpleName) > 1 ? c.binaryName : c.simpleName;
            for (Route r : c.routes) {
                OpenApiWriter.Operation op = new OpenApiWriter.Operation();
                op.method = r.httpMethod;
                op.path = shown(r);
                op.tag = tag;
                op.operationId = c.routes.size() > 1 && sameMethodTwice(c, r)
                        ? r.javaMethod + "_" + r.httpMethod.toLowerCase(java.util.Locale.ROOT)
                        : r.javaMethod;
                op.status = r.status;
                op.consumes = r.consumes;
                op.produces = r.produces;
                op.returnType = r.returnJavaType == null ? "void" : r.returnJavaType;
                op.handBuilt = isResponseType(op.returnType);
                op.view = r.view;
                op.secured = r.secured;
                for (Param p : r.params) {
                    String in = "PATH".equals(p.kind) ? "path" : "QUERY".equals(p.kind) ? "query"
                            : "HEADER".equals(p.kind) ? "header" : "BODY".equals(p.kind) ? "body"
                            : "PART".equals(p.kind) ? "part" : null;
                    if (in == null) {
                        continue;     // bound from the request or the security layer
                    }
                    OpenApiWriter.Param op1 = new OpenApiWriter.Param();
                    op1.in = in;
                    op1.name = p.name;
                    op1.type = p.genericJavaType != null ? p.genericJavaType : p.javaType;
                    op1.required = p.required;
                    op1.defaultValue = p.defaultValue;
                    final Map<String, AnnotationValues> annotations = p.annotations;
                    if (annotations != null && !annotations.isEmpty()) {
                        op1.constraints = new BackendJsonCodecs.ConstraintSource() {
                            @Override
                            public AnnotationValues get(String descriptor) {
                                return annotations.get(descriptor);
                            }
                        };
                    }
                    op.params.add(op1);
                }
                ops.add(op);
            }
        }
        // operationIds must be unique across the document.
        // A suffix can itself be a real method's name (list_2, or an overload's
        // list_get), so every id taken is reserved before any is renamed, and a
        // renamed one skips forward to a free name.
        Set<String> taken = new HashSet<String>();
        Set<String> reserved = new HashSet<String>();
        for (OpenApiWriter.Operation op : ops) {
            reserved.add(op.operationId);
        }
        for (OpenApiWriter.Operation op : ops) {
            if (taken.add(op.operationId)) {
                continue;
            }
            String base = op.operationId;
            int n = 2;
            while (reserved.contains(base + "_" + n) || taken.contains(base + "_" + n)) {
                n++;
            }
            op.operationId = base + "_" + n;
            taken.add(op.operationId);
        }
        java.util.Properties props = ctx.getProjectSettings();
        String title = settingOr("cn1.openapi.title", props == null ? null
                : props.getProperty("codename1.displayName"), "API");
        String version = settingOr("cn1.openapi.version", props == null ? null
                : props.getProperty("codename1.version"), "1.0");
        String security = settings == null ? null : settings.values.get("cn1.openapi.security");
        try {
            return new OpenApiWriter(codecs(ctx)).write(title, version, ops, security);
        } catch (IllegalArgumentException e) {
            ctx.error(e.getMessage());
            return null;
        }
    }

    private String settingOr(String key, String fallback, String last) {
        String v = settings == null ? null : settings.values.get(key);
        if (v != null && v.trim().length() > 0) {
            return v.trim();
        }
        return fallback != null && fallback.trim().length() > 0 ? fallback.trim() : last;
    }

    private static boolean sameMethodTwice(Controller c, Route r) {
        int n = 0;
        for (Route other : c.routes) {
            if (other.javaMethod.equals(r.javaMethod)) {
                n++;
            }
        }
        return n > 1;
    }

    /// The class holding the document: a string literal is limited to 65535 bytes
    /// in a class file, so it is joined from chunks at run time.
    static String openApiSource(String pkg, String json) {
        StringBuilder sb = new StringBuilder();
        if (pkg.length() > 0) {
            sb.append("package ").append(pkg).append(";\n\n");
        }
        sb.append("/** The OpenAPI document of this module, written by the build. */\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("final class ").append(OPENAPI_CLASS).append(" {\n");
        sb.append("    private ").append(OPENAPI_CLASS).append("() {\n    }\n\n");
        sb.append("    static String document() {\n");
        sb.append("        StringBuilder sb = new StringBuilder(").append(json.length())
          .append(");\n");
        for (int i = 0; i < json.length(); i += 8000) {
            sb.append("        sb.append(").append(quote(json.substring(i,
                    Math.min(json.length(), i + 8000)))).append(");\n");
        }
        sb.append("        return sb.toString();\n    }\n}\n");
        return sb.toString();
    }

    /// `target/openapi.json`, beside the classes, for a consumer that wants the
    /// document without starting the server.
    private static void writeOpenApiFile(ProcessorContext ctx, String json) {
        File target = ctx.getOutputClassDir().getParentFile();
        if (target == null) {
            return;
        }
        if (json == null) {
            // An incremental build whose last controller went away: the earlier
            // document would describe routes that no longer exist.
            File stale = new File(target, "openapi.json");
            if (stale.isFile() && !stale.delete()) {
                ctx.getLog().warn("cn1: could not delete the stale target/openapi.json");
            }
            return;
        }
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(
                    new File(target, "openapi.json"));
            try {
                out.write(asciiBytes(json));
            } finally {
                out.close();
            }
        } catch (IOException err) {
            ctx.getLog().warn("cn1: could not write target/openapi.json: " + err.getMessage());
        }
    }

    private boolean hasMvcControllers() {
        for (Controller controller : controllers.values()) if (controller.mvc) return true;
        return false;
    }

    /// What [#WIRING_RESOURCE] holds for this build.
    String wiringRecord(String packageName) {
        StringBuilder sb = new StringBuilder();
        sb.append("package\t").append(packageName).append('\n');
        if (hasMvcControllers()) sb.append("mvc-assets\ttrue\n");
        for (Controller c : controllers.values()) {
            sb.append("router\t").append(c.binaryName).append('\t')
              .append(qualify(c.packageName, c.routerSimpleName)).append('\n');
            for (Route r : c.routes) {
                sb.append("route\t").append(r.httpMethod).append('\t').append(shown(r))
                  .append('\t').append(c.binaryName).append('.').append(r.javaMethod)
                  .append('\t').append(c.binaryName).append('\n');
            }
        }
        for (WebSocketEndpoint e : webSockets.values()) {
            sb.append("socket\t").append(e.path).append('\t').append(e.binaryName).append('\n');
            sb.append("route\tWEBSOCKET\t").append(e.path).append('\t').append(e.binaryName)
              .append('\t').append(e.binaryName).append('\n');
        }
        return sb.toString();
    }

    /// The source of the generated BackendWiring, package-visible so a test can
    /// read what the build decided.
    String generateWiring(String packageName) {
        List<BackendWiringWriter.Router> routers = new ArrayList<BackendWiringWriter.Router>();
        List<String[]> routes = new ArrayList<String[]>();
        for (Controller c : controllers.values()) {
            routers.add(new BackendWiringWriter.Router(c.binaryName,
                    qualify(c.packageName, c.routerSimpleName)));
            for (Route r : c.routes) {
                routes.add(new String[] {r.httpMethod, shown(r),
                        c.binaryName + "." + r.javaMethod, c.binaryName});
            }
        }
        Map<String, String> sockets = new LinkedHashMap<String, String>();
        for (WebSocketEndpoint e : webSockets.values()) {
            sockets.put(e.path, e.binaryName);
            routes.add(new String[] {"WEBSOCKET", e.path, e.binaryName, e.binaryName});
        }
        BackendWiringWriter writer = new BackendWiringWriter(beans);
        for (WebSocketEndpoint e : webSockets.values()) {
            if (e.maxMessageBytes > 0) {
                writer.socketLimits.put(e.path, Long.valueOf(e.maxMessageBytes));
            }
        }
        return writer.write(packageName, routers, sockets, routes);
    }

    /// Whether this module asked for tracing, and under what service name.
    ///
    /// `@OpenTelemetry` on any class with a source in this module, or
    /// `cn1.otel.enabled` in the module's `application.properties`. The
    /// annotation is looked for across the whole class index rather than only on
    /// controllers, so it can sit on whichever class a project keeps its settings
    /// on. Two annotations naming different services is refused: one server
    /// reports as one service, and picking either silently would be a guess.
    void resolveTelemetry(ProcessorContext ctx) {
        telemetry = false;
        telemetryServiceName = null;
        String owner = null;
        for (AnnotatedClass cls : ctx.getClassIndex().values()) {
            AnnotationValues otel = cls.getClassAnnotation(OPEN_TELEMETRY);
            if (otel == null) {
                continue;
            }
            // The same orphan rule the controllers get: a class whose source was
            // deleted left its .class behind, and must not keep tracing on.
            if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                    ctx.getSourceEncoding())) {
                continue;
            }
            // Trimmed: " " is no name at all, and kept raw it reached the entry
            // point and became an empty service.name instead of unknown_service.
            String name = otel.getStringOrDefault("serviceName", "").trim();
            if (telemetry && name.length() > 0 && telemetryServiceName != null
                    && telemetryServiceName.length() > 0 && !name.equals(telemetryServiceName)) {
                ctx.error(cls, "@OpenTelemetry names the service \"" + name + "\" here and \""
                        + telemetryServiceName + "\" on " + owner + ". A server reports as one "
                        + "service; keep one serviceName, or set OTEL_SERVICE_NAME instead.");
                return;
            }
            telemetry = true;
            if (name.length() > 0) {
                telemetryServiceName = name;
                owner = cls.getBinaryName();
            }
        }
        if (!telemetry && propertyEnablesTelemetry(ctx)) {
            telemetry = true;
        }
    }

    /// The C stack `@VirtualThreadStack` asks for, across the whole class index
    /// the way [#resolveTelemetry] looks for `@OpenTelemetry`.
    ///
    /// Several classes may carry it and the LARGEST size wins rather than the
    /// build failing: the runtime call only ever raises the size, so a module
    /// that combines two libraries each asking for its own floor gets what both
    /// need. A value that is not a size is a build error naming the class.
    void resolveVirtualThreadStack(ProcessorContext ctx) {
        virtualThreadStack = 0;
        for (AnnotatedClass cls : ctx.getClassIndex().values()) {
            AnnotationValues vts = cls.getClassAnnotation(VIRTUAL_THREAD_STACK);
            if (vts == null) {
                continue;
            }
            if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                    ctx.getSourceEncoding())) {
                continue;
            }
            String raw = vts.getStringOrDefault("value", "");
            int bytes = parseStackSize(raw);
            if (bytes <= 0) {
                ctx.error(cls, "@VirtualThreadStack(\"" + raw + "\") on " + cls.getBinaryName()
                        + " is not a stack size. Write a positive number of bytes, or a number "
                        + "followed by KB or MB, such as \"512KB\" or \"1MB\".");
                return;
            }
            if (bytes > virtualThreadStack) {
                virtualThreadStack = bytes;
            }
        }
    }

    /// Parses a size the way the Python build hint does, so the annotation and
    /// the hint accept exactly the same spellings.
    static int parseStackSize(String raw) {
        return com.codename1.python.transpiler.api.PythonTranspiler.parseStackSize(raw);
    }

    /// `cn1.otel.enabled` from the module's application properties, the files
    /// Config reads at run time. Only a literal truth value counts: a
    /// `${...}` reference cannot be resolved at build time, and building the
    /// tracer in on a guess would make the switch mean nothing.
    private static boolean propertyEnablesTelemetry(ProcessorContext ctx) {
        // Every profile file too, as for the other linked features: a backend
        // that turns tracing on only in application-prod.properties still needs
        // the tracer built in.
        return applicationPropertyTrue(ctx, OTEL_ENABLED_PROPERTY);
    }

    /// Whether `key` is set to a literal truth value in the module's
    /// `application.properties` or any `application-<profile>.properties` beside
    /// it. A `${...}` reference can't be resolved at build time and doesn't count.
    static boolean applicationPropertyTrue(ProcessorContext ctx, String key) {
        for (File f : applicationPropertyFiles(ctx)) {
            java.util.Properties props = new java.util.Properties();
            InputStream in = null;
            try {
                in = new java.io.FileInputStream(f);
                props.load(in);
            } catch (IOException err) {
                continue;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                        // Only read; nothing to lose.
                    }
                }
            }
            String v = props.getProperty(key);
            if (v != null) {
                v = v.trim();
                if ("true".equalsIgnoreCase(v) || "yes".equalsIgnoreCase(v)
                        || "on".equalsIgnoreCase(v) || "1".equals(v)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The module's `application.properties` and every
    /// `application-<profile>.properties` beside it.
    ///
    /// The first of the searched directories holding either kind is the one read:
    /// a backend may keep only `application-dev.properties`, which Config loads
    /// for that profile, and its settings still need their generated linkage.
    private static List<File> applicationPropertyFiles(ProcessorContext ctx) {
        List<File> files = new ArrayList<File>();
        for (File dir : propertiesDirectories(ctx)) {
            File base = new File(dir, "application.properties");
            if (base.isFile()) {
                files.add(base);
            }
            File[] siblings = dir.listFiles();
            if (siblings != null) {
                java.util.Arrays.sort(siblings);
                for (File f : siblings) {
                    String n = f.getName();
                    if (f.isFile() && n.startsWith("application-") && n.endsWith(".properties")) {
                        files.add(f);
                    }
                }
            }
            if (!files.isEmpty()) {
                return files;
            }
        }
        return files;
    }

    /// The directories [#findProperties] searches, in its order.
    private static List<File> propertiesDirectories(ProcessorContext ctx) {
        List<File> dirs = new ArrayList<File>();
        File classes = ctx.getOutputClassDir();
        if (classes != null) {
            dirs.add(classes);
            if (classes.getParentFile() != null
                    && "target".equals(classes.getParentFile().getName())) {
                File module = classes.getParentFile().getParentFile();
                dirs.add(new File(module, "src/main/resources"));
                dirs.add(module);
            }
        }
        File dir = ctx.getProjectDir();
        if (dir != null) {
            dirs.add(new File(dir, "src/main/resources"));
            dirs.add(dir);
        }
        return dirs;
    }

    /// Whether `key` is set in the module's `application.properties` or any
    /// `application-<profile>.properties` beside it -- what a build can know about
    /// a setting that Config will read at run time.
    static boolean applicationPropertyKnown(ProcessorContext ctx, String key) {
        return applicationProperty(ctx, key) != null;
    }

    /// The first value `key` has in the module's `application.properties` or an
    /// `application-<profile>.properties` beside it, or null for none.
    static String applicationProperty(ProcessorContext ctx, String key) {
        for (File f : applicationPropertyFiles(ctx)) {
            java.util.Properties props = new java.util.Properties();
            InputStream in = null;
            try {
                in = new java.io.FileInputStream(f);
                props.load(in);
            } catch (IOException err) {
                continue;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                        // Only read; nothing to lose.
                    }
                }
            }
            String v = props.getProperty(key);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /// Every value `key` has across the module's `application.properties` and
    /// its `application-<profile>.properties` files: one profile may name a
    /// different broker than another, and the build must include each.
    static List<String> applicationPropertyValues(ProcessorContext ctx, String key) {
        List<String> out = new ArrayList<String>();
        for (File f : applicationPropertyFiles(ctx)) {
            java.util.Properties props = loadProperties(ctx, f);
            String v = props == null ? null : props.getProperty(key);
            if (v != null && !out.contains(v.trim())) {
                out.add(v.trim());
            }
        }
        return out;
    }

    /// The module's base `application.properties`, loaded, or null when it has
    /// none or it can't be read.
    /// `cn1.web.springEmptyResponses=true` in the base application.properties:
    /// a handler with nothing to send answers as Spring MVC does. A void method
    /// sends 200 rather than 204, and a method that returns null sends its status
    /// (200, or its @ResponseStatus) with an empty body rather than 404. Off, the
    /// router keeps its own answers, which its documentation promises.
    static boolean springEmptyResponses(ProcessorContext ctx) {
        java.util.Properties base = baseApplicationProperties(ctx);
        String v = base == null ? null : base.getProperty(SPRING_EMPTY_KEY);
        return v != null && "true".equalsIgnoreCase(v.trim());
    }

    static final String SPRING_EMPTY_KEY = "cn1.web.springEmptyResponses";

    static java.util.Properties baseApplicationProperties(ProcessorContext ctx) {
        return loadProperties(ctx, applicationProperties(ctx));
    }

    /// The module's `application-<profile>.properties`, loaded, or null when it
    /// has none. Looked for where the base file is looked for, and independently
    /// of it: a module may keep only `application-test.properties`, and a test on
    /// that profile must still get its settings.
    static java.util.Properties profileApplicationProperties(ProcessorContext ctx,
                                                             String profile) {
        if (profile == null || profile.length() == 0) {
            return null;
        }
        return loadProperties(ctx, findProperties(ctx, "application-" + profile + ".properties"));
    }

    /// `f` loaded as UTF-8, or null when it is null or unreadable. As UTF-8
    /// because that is how Config reads the same file at run time:
    /// Properties.load(InputStream) decodes ISO-8859-1, so a value with an accent
    /// in it -- a password -- was compiled in as different characters from the
    /// ones the server reads from the file.
    private static java.util.Properties loadProperties(ProcessorContext ctx, File f) {
        if (f == null) {
            return null;
        }
        java.util.Properties props = new java.util.Properties();
        java.io.Reader in = null;
        try {
            in = new java.io.InputStreamReader(new java.io.FileInputStream(f),
                    java.nio.charset.StandardCharsets.UTF_8);
            props.load(in);
            return props;
        } catch (IOException err) {
            ctx.getLog().warn("Could not read " + f + ": " + err.getMessage());
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // Only read; nothing to lose.
                }
            }
        }
    }

    /// The backend module's `application.properties`, or null.
    ///
    /// Looked for beside the module that owns the output directory FIRST
    /// (`<module>/target/classes`), because that is the file Config reads when the
    /// module is run -- and the context's project directory is not reliably that
    /// module: the annotation goal resolves it as the Codename One project, which
    /// in a multi-module application is `common`. The packaging goal does pass the
    /// module itself, which is the fallback.
    private static File applicationProperties(ProcessorContext ctx) {
        return findProperties(ctx, "application.properties");
    }

    /// `name` in the places [#applicationProperties] searches, in its order.
    private static File findProperties(ProcessorContext ctx, String name) {
        // Where a project keeps it, in the order Maven would see it. The copy in
        // the classes directory FIRST: the documented layout is
        // src/main/resources/application.properties, which process-resources has
        // already copied there by the time this runs -- and looking only beside
        // the module missed it, so cn1.otel.enabled=true in the standard place
        // never linked the tracer. The source copy covers a build that skipped
        // the resources phase; the module and project directories, the other
        // places Config reads it from at run time.
        List<File> candidates = new ArrayList<File>();
        File classes = ctx.getOutputClassDir();
        if (classes != null) {
            candidates.add(new File(classes, name));
            if (classes.getParentFile() != null
                    && "target".equals(classes.getParentFile().getName())) {
                File module = classes.getParentFile().getParentFile();
                candidates.add(new File(module, "src/main/resources/" + name));
                candidates.add(new File(module, name));
            }
        }
        File dir = ctx.getProjectDir();
        if (dir != null) {
            candidates.add(new File(dir, "src/main/resources/" + name));
            candidates.add(new File(dir, name));
        }
        for (File file : candidates) {
            if (file.isFile()) {
                return file;
            }
        }
        return null;
    }

    /// Whether this module has server-side daos for the entry point to register.
    ///
    /// Asked two ways because neither alone is enough. The generated bootstrap
    /// on disk is the exact answer, and it is there because the ORM processor
    /// runs before this one -- but its entities can come from a jar rather than
    /// from this module. The class index is the other half: a module with an
    /// `@Entity` of its own must reference the bootstrap whether or not the file
    /// is there yet, so a build where the two processors ran in the wrong order
    /// fails to compile rather than starting a server whose registry is empty.
    private static boolean hasGeneratedDaos(ProcessorContext ctx) {
        File bootstrap = new File(ctx.getOutputClassDir(),
                OrmAnnotationProcessor.BACKEND_BOOTSTRAP_BINARY.replace('.', File.separatorChar)
                        + ".class");
        if (bootstrap.isFile()) {
            return true;
        }
        for (AnnotatedClass cls : ctx.getClassIndex().values()) {
            if (cls.getClassAnnotation(OrmAnnotationProcessor.ENTITY_DESC) == null) {
                continue;
            }
            // THE SAME BACKING-SOURCE QUESTION THE ORM PROCESSOR ASKS, because
            // this is the other half of one decision and only half of it was
            // fixed.
            //
            // Maven does not clean target/classes between incremental builds, so
            // deleting the last entity source leaves its annotated .class behind.
            // The ORM processor now ignores that class and DELETES the stale
            // BackendDaoBootstrap -- and this loop went on answering true, so the
            // generated BackendApplication referenced a bootstrap that had just
            // been removed and the module would not compile until mvn clean.
            //
            // The index holds this project's own compiled output, so a class in
            // it with no source under these roots is an orphan. Entities that
            // live in a DEPENDENCY are unaffected: they have no source here by
            // construction, and the bootstrap-on-disk branch above is what
            // answers for them.
            if (BuildHintAnnotationProcessor.hasBackingSource(cls,
                    ctx.getCompileSourceRoots(), ctx.getSourceEncoding())) {
                return true;
            }
        }
        return false;
    }

    /** A route as a byte[] constant, which is what the request is compared against. */
    /// The route's template as it was written, for everything a person or
    /// another program reads -- the matched route, trace spans, OpenAPI, the
    /// route table: `/files/**` and not the `{*cn1Rest}` it is matched as.
    static String shown(Route route) {
        if (!route.slashed) {
            return route.pattern;
        }
        String p = route.pattern;
        if (p.endsWith("{cn1Rest}")) {
            return p.substring(0, p.length() - "{cn1Rest}".length()) + "/**";
        }
        // A {*name} matched with its slash folded in: shown as written.
        int open = p.lastIndexOf('{');
        return p.substring(0, open) + "/{*" + p.substring(open + 1);
    }

    /** Where a route pattern stops being ASCII, or -1. See buildRoute. */
    private static int firstNonAscii(String pattern) {
        for (int i = 0; i < pattern.length(); i++) {
            if (pattern.charAt(i) > 0x7f) {
                return i;
            }
        }
        return -1;
    }

    private static String byteArrayLiteral(String value) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c > 0x7f) {
                // A route pattern is written in source, and a non-ASCII one would have
                // to be compared against its percent-encoded form on the wire.
                throw new IllegalArgumentException("Route patterns must be ASCII: " + value);
            }
            if (i > 0) {
                sb.append(", ");
            }
            sb.append((int) c);
        }
        return sb.append("}").toString();
    }

    private static String stringArrayLiteral(List<String> values) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(quote(values.get(i)));
        }
        return sb.append("}").toString();
    }

    static String quote(String value) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\r') {
                sb.append("\\r");
            } else if (c < 0x20 || c > 0x7e) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.append('"').toString();
    }
}
