/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
import com.codename1.maven.annotations.ClassScanner;
import com.codename1.maven.annotations.AnnotationValues;
import com.codename1.maven.annotations.FieldInfo;
import com.codename1.maven.annotations.JavaSourceCompiler;
import com.codename1.maven.annotations.MethodInfo;
import com.codename1.maven.annotations.ProcessingException;
import com.codename1.maven.annotations.ProcessorContext;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/// Build-time `@Entity` processor. For every entity class it generates one
/// `XxxCn1Dao` and registers it through a generated `cn1app.DaoBootstrap`.
///
/// It has TWO flavours, because the same annotations describe the same entity
/// on both sides of an application and the two sides have different databases
/// under them:
///
/// - a module compiled against the Codename One core gets a dao over
///   `com.codename1.db.Database`, reading columns through `Row` / `Cursor` --
///   the same surface `SQLMap` uses internally, but without runtime
///   `putClientProperty` plumbing;
/// - a module compiled against the server-side backend runtime gets a
///   `com.codename1.backend.orm.EntityDefinition`, from which the runtime
///   builds statements for whichever of SQLite, PostgreSQL or MySQL the
///   connection turns out to be.
///
/// The flavour is detected from the compile classpath and can be forced with
/// `-Dcn1.backendOrm=true|false`. The entity source is identical either way,
/// which is the point: one class, stored in the app's SQLite file and in the
/// server's PostgreSQL.
public final class OrmAnnotationProcessor extends AbstractAnnotationProcessor
        implements com.codename1.maven.annotations.ProcessesInterfaces {

    public static final String ENTITY_DESC = "Lcom/codename1/annotations/Entity;";
    /// A Java migration, registered beside the project's migration scripts.
    static final String MIGRATION_DESC = "Lcom/codename1/annotations/db/Migration;";
    private static final String MIGRATION_CALLBACK = "com/codename1/migration/MigrationCallback";
    public static final String ID_DESC = "Lcom/codename1/annotations/Id;";
    public static final String COLUMN_DESC = "Lcom/codename1/annotations/Column;";
    public static final String DB_TRANSIENT_DESC = "Lcom/codename1/annotations/DbTransient;";
    /// The marker every generated source here carries, so that the class this
    /// processor wrote on a previous pass is not read as a name collision on
    /// the next one. See wouldReplaceAnExistingClass.
    private static final String REPOSITORY_GENERATED_DESC = "Lcom/codename1/impl/orm/GeneratedRepository;";
    private static final String GENERATED_DESC = "Lcom/codename1/backend/annotations/Generated;";

    static final String BOOTSTRAP_BINARY = "cn1app.DaoBootstrap";
    static final String BOOTSTRAP_SIMPLE = "DaoBootstrap";
    static final String BOOTSTRAP_PACKAGE = "cn1app";

    /// The server-side names, which are deliberately NOT the client's.
    ///
    /// An entity can live in a module both halves of an application depend on,
    /// and that module's own build generates the CLIENT dao into its jar. If the
    /// backend flavour reused the name, that jar and this module's output would
    /// each hold a class of the same name -- and the one javac happened to pick
    /// references `com.codename1.db.Database`, which the server runtime does not
    /// have. Different names mean both daos can sit on one classpath, which is
    /// exactly what a shared entity produces.
    static final String BACKEND_DAO_SUFFIX = "Cn1BackendDao";
    static final String BACKEND_BOOTSTRAP_BINARY = "cn1app.BackendDaoBootstrap";
    static final String BACKEND_BOOTSTRAP_SIMPLE = "BackendDaoBootstrap";

    /// Method annotations only a generated repository reads; anywhere else they
    /// would be ignored, so finding one outside an @Repository is a build error.
    private static final String[] REPOSITORY_METHOD_ANNOTATIONS = {"Query", "Modifying", "Lock"};
    /// The attribute of the context that names a `@Synced` entity, wherever on
    /// the classpath it was found.
    static final String SYNCED_ENTITY = "cn1.synced.entity";
    private static final String SYNCED_DESC = "Lcom/codename1/annotations/db/Synced;";
    private static final String SYNCED_FILE_DESC = "Lcom/codename1/annotations/db/SyncedFile;";
    private static final Set<String> DESCRIPTORS;
    static {
        Set<String> s = new LinkedHashSet<String>();
        s.add(ENTITY_DESC);
        s.add(RepositoryGenerator.REPOSITORY);
        s.add(MIGRATION_DESC);
        s.add(SYNCED_DESC);
        for (String annotation : REPOSITORY_METHOD_ANNOTATIONS) s.add(RepositoryGenerator.PREFIX + annotation + ";");
        DESCRIPTORS = Collections.unmodifiableSet(s);
    }

    /// The `@Migration` classes of this module, collected for [MigrationGenerator].
    private final java.util.List<MigrationGenerator.Item> javaMigrations =
            new java.util.ArrayList<MigrationGenerator.Item>();

    private final TreeMap<String, EntityClass> accepted = new TreeMap<String, EntityClass>();

    /// Whether this module's daos go over the server-side backend runtime
    /// rather than over the Codename One core. Settled once in [#start].
    private boolean backend;
    private final List<AnnotatedClass> repositories = new ArrayList<AnnotatedClass>();

    /// Set to skip the detection in [#start]. The native packaging goal knows
    /// the answer and the classpath cannot tell it: `cn1:backend-package`
    /// deliberately compiles against the JavaAPI with the runtime EXCLUDED from
    /// the classpath it passes here, so a detection reading that classpath
    /// concludes "not a backend module" for the one build that most certainly
    /// is one.
    private Boolean forcedFlavour;
    private Set<String> dependencyOverlays = Collections.emptySet();

    /** Runs after every processor has written its classes, including generated callers. */
    public void enhance(ProcessorContext ctx) throws ProcessingException {
        try { OrmEnhancer.enhance(accepted,ctx); }
        catch(IOException error) { throw new ProcessingException("ORM enhancement failed: "+error.getMessage(),error); }
    }

    @Override
    public Set<String> getAnnotationDescriptors() {
        return DESCRIPTORS;
    }

    /// A migration callback has no annotation: it is known by its interface.
    @Override
    public Set<String> getInterfaceInternalNames() {
        return java.util.Collections.singleton(MIGRATION_CALLBACK);
    }

    @Override
    public void start(ProcessorContext ctx) throws ProcessingException {
        accepted.clear();
        repositories.clear();
        javaMigrations.clear();
        if (!analysisOnly) try { dependencyOverlays=OrmEnhancer.prepare(ctx); }
        catch(IOException error) { throw new ProcessingException("Could not refresh enhanced dependencies",error); }
        if (forcedFlavour != null) {
            backend = forcedFlavour.booleanValue();
            return;
        }
        // BOTH RUNTIMES ON ONE CLASSPATH IS REFUSED, not guessed at.
        //
        // The classpath answers this question by which Database is on it, and
        // when both are it answers nothing -- so the old fallback quietly chose
        // the CLIENT flavour. For a backend module that pulls the core in
        // through a shared library that is the wrong half: the pass emits
        // Cn1Dao and DaoBootstrap instead of backend entity definitions, and a
        // generated backend entry point then references a BackendDaoBootstrap
        // nothing wrote, or starts with no entities registered at all. It also
        // made the two passes disagree, because backend-package forces the
        // backend flavour and the ordinary process-annotations pass did not.
        //
        // Refusing is the honest answer to an ambiguous classpath, and it is
        // one property away from being unambiguous. The shared-contract module
        // in this repository already sets it, which is what showed that the
        // classpath cannot decide this on its own.
        //
        // AFTER the property, not before it: -Dcn1.backendOrm is exactly the
        // answer this refusal asks for, so checking the classpath first refuses
        // the very builds that had already supplied it. That is not theoretical
        // -- it failed this repository's own contract build, which passes the
        // property on the command line.
        // ONLY true OR false. Anything else is refused rather than read as one of
        // them: "true".equalsIgnoreCase(v) makes every other spelling mean FALSE,
        // so -Dcn1.backendOrm=ture silently selected the client flavour AND
        // skipped the ambiguity guard below, which is the one case that guard
        // exists for. In a backend module carrying both runtimes the client
        // sources then compile, because the core classes really are there, and
        // the packaged server comes out with none of its backend registrations --
        // a typo, a green build, and a server that does nothing.
        String settled = System.getProperty(BACKEND_ORM_PROPERTY);
        if (settled != null && settled.length() > 0) {
            if ("true".equalsIgnoreCase(settled)) {
                backend = true;
                return;
            }
            if ("false".equalsIgnoreCase(settled)) {
                backend = false;
                return;
            }
            ctx.error("-D" + BACKEND_ORM_PROPERTY + "=" + settled + " is not a value "
                    + "this understands. It selects which ORM the @Entity classes in "
                    + "this module are stored through, and the only answers are true "
                    + "for the server-side backend and false for the client.");
            return;
        }
        if (onCompileClasspath(ctx, BACKEND_DATABASE)
                && onCompileClasspath(ctx, CLIENT_DATABASE)) {
            ctx.error("this module has both the Codename One core and the "
                    + "server-side backend on its compile classpath, so which ORM "
                    + "its @Entity classes are stored through cannot be read from "
                    + "the classpath. Set -Dcn1.backendOrm=true for a server module "
                    + "or -Dcn1.backendOrm=false for a client one.");
            return;
        }
        backend = isBackendModule(ctx);
    }

    /// Generates server-side daos whatever the classpath looks like. See
    /// [#forcedFlavour].
    public void setBackendFlavour(boolean serverSide) {
        this.forcedFlavour = Boolean.valueOf(serverSide);
    }

    /// Settles the flavour outright when the classpath cannot. Read in one
    /// place, [#start], so there is one spelling of what it accepts.
    private static final String BACKEND_ORM_PROPERTY = "cn1.backendOrm";

    /// The two classes whose presence tells the runtimes apart.
    private static final String BACKEND_DATABASE = "com/codename1/backend/Database.class";
    private static final String CLIENT_DATABASE = "com/codename1/db/Database.class";

    /// Which runtime this module's entities are stored through.
    ///
    /// Reached only when `-Dcn1.backendOrm` was NOT set -- [#start] settles that
    /// case, and validates it -- and only when the classpath is unambiguous,
    /// which [#start] also checks. Reading the property here as well was one
    /// spelling of "true" in two places, and the second one had no way to
    /// report a value it did not understand.
    ///
    /// The backend flavour when the backend's `Database` is on the
    /// compile classpath and the core's is not. A client module has the core
    /// and not the backend, so it takes the other branch and nothing about
    /// existing projects changes. A module with BOTH never reaches here --
    /// [#start] refuses it rather than letting this pick a half.
    private static boolean isBackendModule(ProcessorContext ctx) {
        return onCompileClasspath(ctx, BACKEND_DATABASE)
                && !onCompileClasspath(ctx, CLIENT_DATABASE);
    }

    /// Whether a class file is on the compile classpath, as a directory entry or
    /// a jar entry. Nothing is loaded and nothing is parsed: a build must not run
    /// a dependency's static initialisers to answer a question about its shape.
    private static boolean onCompileClasspath(ProcessorContext ctx, String entryName) {
        for (String element : ctx.getCompileClasspath()) {
            File file = new File(element);
            if (file.isDirectory()) {
                if (new File(file, entryName.replace('/', File.separatorChar)).isFile()) {
                    return true;
                }
                continue;
            }
            if (!file.isFile()) {
                continue;
            }
            try {
                ZipFile zip = new ZipFile(file);
                try {
                    if (zip.getEntry(entryName) != null) {
                        return true;
                    }
                } finally {
                    zip.close();
                }
            } catch (IOException unreadable) {
                // An unreadable entry is not an answer. Nothing to report: this
                // question is asked of every classpath element, and most of them
                // are legitimately not archives.
                continue;
            }
        }
        return false;
    }

    @Override
    public void processClass(AnnotatedClass cls, ProcessorContext ctx) throws ProcessingException {
        if (cls.getClassAnnotation(RepositoryGenerator.REPOSITORY) == null) {
            for (com.codename1.maven.annotations.MethodInfo method : cls.getMethods()) {
                for (String annotation : REPOSITORY_METHOD_ANNOTATIONS) {
                    if (method.getAnnotation(RepositoryGenerator.PREFIX + annotation + ";") != null) {
                        ctx.error(cls.getBinaryName() + "." + method.getName() + ": @" + annotation
                                + " applies only to methods of an @Repository interface, and is ignored here");
                    }
                }
            }
        }
        if (cls.getClassAnnotation(RepositoryGenerator.REPOSITORY) != null
                && BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(), ctx.getSourceEncoding())) {
            repositories.add(cls);
        }
        processClass(cls, ctx, true);
    }

    /// Records a `@Migration` class for the generated migration set.
    ///
    /// Only this module's own: a migration belongs to the application that ships it, and
    /// one found on the classpath of a second module would run there too.
    private void collectJavaMigration(AnnotatedClass cls, ProcessorContext ctx) {
        // The same stale-class rule entities follow: a deleted source leaves its
        // annotated class file in target/classes until somebody runs clean.
        if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                ctx.getSourceEncoding())) {
            return;
        }
        AnnotationValues values = cls.getClassAnnotation(MIGRATION_DESC);
        String version = values.getString("version");
        String description = values.getString("description");
        if (version == null || !MigrationGenerator.isVersion(version)) {
            ctx.error(cls, "@Migration on " + cls.getBinaryName() + " needs a version made of digits "
                    + "separated by dots, such as \"4\" or \"2026.05.21\"; got " + version);
            return;
        }
        if (description == null || description.trim().length() == 0) {
            ctx.error(cls, "@Migration on " + cls.getBinaryName() + " needs a description");
            return;
        }
        if (cls.isInterface() || cls.isAbstract() || !cls.isPublic()
                || !cls.getSourceName().equals(cls.getBinaryName())) {
            ctx.error(cls, "@Migration " + cls.getBinaryName() + " must be a public, concrete, top-level "
                    + "class with a public no-argument constructor: the generated migration set "
                    + "constructs it by name.");
            return;
        }
        if (!cls.getInterfaceInternalNames().contains("com/codename1/migration/JavaMigration")) {
            ctx.error(cls, "@Migration " + cls.getBinaryName()
                    + " must implement com.codename1.migration.JavaMigration");
            return;
        }
        MigrationGenerator.Item item = new MigrationGenerator.Item();
        item.version = version.replace('_', '.');
        item.description = description;
        item.javaClass = cls.getBinaryName();
        javaMigrations.add(item);
    }

    /// A class of this module implementing `MigrationCallback`, which the generated
    /// set constructs and registers, as Spring Boot hands Flyway its `Callback` beans.
    private void collectMigrationCallback(AnnotatedClass cls, ProcessorContext ctx) {
        if (!BuildHintAnnotationProcessor.hasBackingSource(cls, ctx.getCompileSourceRoots(),
                ctx.getSourceEncoding())) {
            return;
        }
        if (cls.isInterface() || cls.isAbstract()) {
            return;
        }
        // The generated class is in a package, from where one without a package cannot
        // be named, and it has nothing to do about what a constructor throws.
        if (!cls.isPublic() || !cls.getSourceName().equals(cls.getBinaryName())
                || cls.getBinaryName().indexOf('.') < 0 || !hasPlainConstructor(cls)) {
            // Not an error: the application may well construct this one itself and
            // hand it to a migration set of its own, as with an anonymous class.
            ctx.getLog().info("MigrationCallback " + cls.getBinaryName() + " is not registered by the build: "
                    + "that takes a public, top-level class in a package, with a public no-argument constructor "
                    + "that declares no exception. The application can register it itself.");
            return;
        }
        MigrationGenerator.Item item = new MigrationGenerator.Item();
        item.event = "java";
        item.description = cls.getBinaryName();
        item.javaClass = cls.getBinaryName();
        javaMigrations.add(item);
    }

    /// @param fromThisModule whether `cls` came out of this module's own
    ///     `target/classes`, and so must still have a source file behind it.
    ///     False for the classpath scan, whose entities live in a DEPENDENCY and
    ///     legitimately have no source under these roots.
    private void processClass(AnnotatedClass cls, ProcessorContext ctx, boolean fromThisModule)
            throws ProcessingException {
        if (cls.isSynthetic()) return;
        if (fromThisModule && dependencyOverlays.contains(cls.getBinaryName())) return;
        if (fromThisModule && cls.getClassAnnotation(MIGRATION_DESC) != null) {
            collectJavaMigration(cls, ctx);
        }
        if (fromThisModule && ctx.isImplementedBy(MIGRATION_CALLBACK, cls)) {
            collectMigrationCallback(cls, ctx);
        }
        AnnotationValues entityAnn = cls.getClassAnnotation(ENTITY_DESC);
        if (entityAnn == null) {
            if (fromThisModule && cls.getClassAnnotation(SYNCED_DESC) != null && BuildHintAnnotationProcessor.hasBackingSource(
                    cls, ctx.getCompileSourceRoots(), ctx.getSourceEncoding())) {
                ctx.error(cls, "@Synced applies to an @Entity, which " + cls.getBinaryName() + " is not");
            }
            return;
        }
        // A DELETED ENTITY LEAVES ITS CLASS FILE BEHIND. Maven does not clean
        // target/classes between incremental builds, so an entity whose source was
        // deleted or renamed is still there, still annotated, and is still accepted
        // here -- which keeps `accepted` non-empty, so finish() never reaches
        // removeAStaleBootstrap and regenerates the dao and the bootstrap entry for
        // a class the developer removed. The backend then registers it and can
        // recreate its table, and nothing says why until someone runs mvn clean.
        //
        // The same check RestControllerAnnotationProcessor uses for the same
        // problem, and it is conservative in the right direction: only a class it
        // can positively show has no source is skipped, so a live one is never
        // dropped.
        //
        // NOT applied to the classpath scan. An entity is the one class both halves
        // of an application own, so the natural place for it is a module they both
        // depend on -- and those classes have no source under THIS module's roots
        // by construction. Filtering them here would delete the main use case.
        if (fromThisModule && !BuildHintAnnotationProcessor.hasBackingSource(
                cls, ctx.getCompileSourceRoots(), ctx.getSourceEncoding())) {
            return;
        }
        if (cls.isInterface()) {
            ctx.error(cls, "@Entity requires a concrete class; " + cls.getBinaryName()
                    + " is abstract or an interface");
            return;
        }
        // A NESTED ENTITY IS REFUSED, and the refusal is the whole of the support
        // rather than a missing feature nobody noticed.
        //
        // A public static member class can perfectly well have a public no-arg
        // constructor, so this processor accepted one -- and then wrote its
        // BINARY name, p.Outer$Note, into every type reference the dao emits.
        // javac reads that as a top-level identifier and cannot resolve it, so
        // the generated source did not compile for a class already approved.
        //
        // Using the source form fixes that one layer and uncovers two more: the
        // dao's own name inherits the "$", and the translated header it produces
        // is named from a different spelling, so the bootstrap fails to build --
        // and flattening THAT leaves the nested entity class itself with no
        // header emitted at all. Measured, in that order, each one behind the
        // last. Supporting nested entities properly is a translator change, not
        // a processor one, so this says so instead of generating output that
        // cannot be built.
        // getSourceName answers the binary name for a top-level class and the
        // dotted form for a nested one, decided from the InnerClasses attribute
        // rather than from the dollar sign -- which matters, because a dollar is
        // legal in a top-level name and the two spellings are not interchangeable.
        if (!cls.getSourceName().equals(cls.getBinaryName())) {
            ctx.error(cls, "@Entity " + cls.getBinaryName() + " is a nested class. "
                    + "Entities have to be top-level: the generated dao refers to the "
                    + "entity by name, and a nested one cannot be named from the "
                    + "top-level source the generator writes. Move it into a file of "
                    + "its own.");
            return;
        }
        // A record has no no-arg constructor and needs none: it is built through
        // its canonical constructor, from every component at once.
        // A Kotlin entity is given one, as the kotlin-noarg compiler plugin
        // gives a JPA entity one in a Spring Boot build: written into the class
        // file before the dao that calls it compiles. It runs no initializer,
        // as that plugin's does not; the session fills every mapped field.
        if (!cls.isRecord() && !cls.isAbstract() && !hasPublicNoArgConstructor(cls)
                && KotlinClasses.isKotlin(cls) && KotlinClasses.addNoArgConstructor(ctx, cls, !analysisOnly)) {
            ctx.getLog().info("cn1: gave the Kotlin entity " + cls.getBinaryName()
                    + " a no-argument constructor");
        } else if (!cls.isRecord() && !cls.isAbstract() && !hasPublicNoArgConstructor(cls)) {
            ctx.error(cls, "@Entity class " + cls.getBinaryName()
                    + " must declare a public no-arg constructor");
            return;
        }

        EntityClass ec = new EntityClass();
        ec.binaryName = cls.getBinaryName();ec.abstractClass=cls.isAbstract();ec.parent=cls.getSuperInternalName();
        ec.simpleName = simpleName(cls.getBinaryName());
        ec.packageName = packageOf(cls.getBinaryName());
        ec.record = cls.isRecord();
        ec.publicType = cls.isPublic();
        // A record's instance fields ARE its components, in declaration order:
        // javac allows no other instance field in one. That order is the
        // canonical constructor's parameter list.
        if (ec.record) for (FieldInfo field : cls.getFields()) {
            if (field.isStatic()) continue;
            String generic = genericSourceType(field.getSignature());
            ec.components.add(new String[] {field.getName(), generic != null ? generic
                    : sourceType(org.objectweb.asm.Type.getType(field.getDescriptor()))});
        }
        ec.daoSimpleName = ec.simpleName + (backend ? BACKEND_DAO_SUFFIX : "Cn1Dao");
        ec.daoBinaryName = (ec.packageName.length() == 0)
                ? ec.daoSimpleName
                : ec.packageName + "." + ec.daoSimpleName;
        Object indexes=entityAnn.get("indexes");
        if(indexes instanceof List) for(Object index:(List)indexes) ec.indexes.add((AnnotationValues)index);
        String table = unquoteName(entityAnn.getString("table"));
        ec.tableName = (table == null || table.length() == 0) ? physical(ec.simpleName) : table;
        AnnotationValues searchable = cls.getClassAnnotation("Lcom/codename1/backend/annotations/Searchable;");
        if (searchable != null) {
            String index = searchable.getString("index");
            ec.searchIndex = index == null || index.length() == 0 ? asciiLower(ec.tableName) : index;
            if (!validSearchIndex(ec.searchIndex)) {
                ctx.error(cls, "@Searchable index '" + ec.searchIndex + "' of " + ec.binaryName
                        + " must be lowercase letters, digits, '-' and '_', not starting with '-' or '_'");
            }
        }
        if (backend && tooLongForAnEngine(ec.tableName)) {
            ctx.error(cls, "@Entity " + ec.binaryName + " is stored in a table named '"
                    + ec.tableName + "', which is " + utf8Length(ec.tableName) + " bytes. "
                    + "MySQL refuses an identifier over 64 and PostgreSQL silently "
                    + "TRUNCATES past 63, so the name has to fit in "
                    + MAX_IDENTIFIER_BYTES + ".");
            return;
        }

        String[] events={"PrePersist","PostPersist","PreUpdate","PostUpdate","PreRemove","PostRemove","PostLoad"};
        Map<MethodInfo,String> methodOwners=new java.util.IdentityHashMap<MethodInfo,String>();
        for (MethodInfo method : persistentMethods(cls,ctx,methodOwners)) for (int event=0;event<events.length;event++) {
            if (method.getAnnotations().containsKey("Lcom/codename1/annotations/db/"+events[event]+";")) {
                if (!"()V".equals(method.getDescriptor()) || method.isStatic() || method.isAbstract()) {
                    ctx.error(cls,"Lifecycle callback must be a non-static, non-abstract void method with no parameters: "+method.getName());
                } else {
                    // Any access, like a persistent field: a non-public callback
                    // is called through a static accessor OrmEnhancer weaves into
                    // its declaring class, so the generated model never needs
                    // reflection to reach it.
                    // The call is cast to the declaring class so the accessor
                    // is resolved from there: a private callback of a mapped
                    // superclass is not overridden by a subclass method of the
                    // same name, and `e.name()` would resolve to that one.
                    String call="e."+method.getName()+"()";
                    if (!method.isPublic()) {
                        hideCallback(ec,methodOwners.get(method),method);
                        call="(("+methodOwners.get(method).replace('/','.')+")(Object)e)."+method.getName()+"()";
                    }
                    ec.callbacks[event]=ec.callbacks[event]==null?call:ec.callbacks[event]+"; "+call;
                }
            }
        }

        for (FieldPath fieldPath : persistentFields(cls,ec,ctx,"",new LinkedHashSet<String>())) {
            FieldInfo f=fieldPath.field;
            if (f.isStatic()) continue;
            if (f.getName().startsWith("this$")) continue;
            if (f.getAnnotation(DB_TRANSIENT_DESC) != null) continue;
            // Private, package-private and protected fields are persistent like
            // public ones. The generated model cannot name them in source, so it
            // is compiled against public copies of the declaring classes and
            // OrmEnhancer then routes every access through a static accessor
            // woven into the declaring class -- straight-line code, so it works
            // on ParparVM, which has no reflection to fall back on.
            // A record is read through its public accessors and never written,
            // so nothing has to be woven into it.
            if (!ec.record) hide(ec,fieldPath.owner.replace('.','/'),f);
            RelationField relationship = relation(f, ec, ctx);
            if (relationship != null) {
                if (f.getAnnotation(SYNCED_FILE_DESC) != null) { ctx.error(cls, syncedFile(ec, fieldPath.path)); continue; }
                // Element collections and relationships keep their own column
                // format; a @Temporal there would be silently ignored.
                if(f.getAnnotation("Lcom/codename1/annotations/db/Temporal;")!=null) { ctx.error(cls,"@Temporal applies to a single date or time field, not a relationship or collection: "+fieldPath.path);continue; }
                if(fieldPath.prefix.length()>0) { ctx.error(cls,"Relationships inside embeddables are not supported: "+fieldPath.path);continue; }
                relationship.declaringType=fieldPath.declaringType;relationship.index=ec.relations.size(); ec.relations.add(relationship); continue; }
            PersistedField pf = new PersistedField();
            pf.primitive = f.getDescriptor().length()==1;
            pf.javaType = org.objectweb.asm.Type.getType(f.getDescriptor()).getClassName();
            pf.fieldName = fieldPath.path;pf.declaringType=fieldPath.declaringType;
            pf.embeddedParent = fieldPath.prefix;
            pf.version = f.getAnnotation("Lcom/codename1/annotations/db/Version;") != null;
            pf.tenant = f.getAnnotation("Lcom/codename1/backend/annotations/TenantId;") != null;
            pf.sortKey = f.getAnnotation("Lcom/codename1/backend/annotations/SortKey;") != null;
            pf.searchField = f.getAnnotation("Lcom/codename1/backend/annotations/SearchField;") != null;
            pf.syncFile = f.getAnnotation(SYNCED_FILE_DESC) != null;
            pf.kind = PropertyTypeKind.of(f);
            pf.record = ec.record;
            if(f.isFinal() && !ec.record && pf.kind.kind!=PropertyTypeKind.Kind.PROPERTY) ctx.error(cls,"Persistent fields must be writable: "+pf.fieldName);
            AnnotationValues conversion=f.getAnnotation("Lcom/codename1/annotations/db/Convert;");
            if(conversion!=null) {
                Object converter=conversion.get("converter"),storage=conversion.get("storageType");
                if(!(converter instanceof org.objectweb.asm.Type)) { ctx.error(cls,"Missing converter for "+pf.fieldName);continue; }
                pf.converter=((org.objectweb.asm.Type)converter).getClassName();pf.domainType=org.objectweb.asm.Type.getType(f.getDescriptor()).getClassName();
                pf.kind=PropertyTypeKind.scalar(storage instanceof org.objectweb.asm.Type?((org.objectweb.asm.Type)storage).getClassName():"java.lang.String");
                AnnotatedClass converterClass=findType(pf.converter,ctx);
                if(converterClass==null || !hasPublicNoArgConstructor(converterClass)) ctx.error(cls,"Converter requires a public no-arg constructor: "+pf.converter);
                if(f.getAnnotation(ID_DESC)!=null || pf.version || ec.embeddedId!=null && pf.fieldName.startsWith(ec.embeddedId+".")) ctx.error(cls,"Identifier and version fields cannot declare converters");
            }
            // @Lob is accepted for a ported JPA entity and changes no column: every
            // string and byte column is already a large one (see Lob). Only the type is checked.
            if(f.getAnnotation("Lcom/codename1/annotations/db/Lob;")!=null && !("java.lang.String".equals(pf.javaType)
                    || "byte[]".equals(pf.javaType) || "char[]".equals(pf.javaType) || pf.converter!=null)) {
                ctx.error(cls,"@Lob applies to a String, char[] or byte[] field: "+pf.fieldName);
            }
            AnnotationValues temporal=f.getAnnotation("Lcom/codename1/annotations/db/Temporal;");
            if(temporal!=null) {
                // A native date or timestamp column, opted into per field. It is
                // a built-in converter to UTC ISO text -- the form every engine
                // accepts for those columns -- so writes, loads and query
                // parameters all take the path a @Convert field already takes.
                Object value=temporal.get("value");
                boolean day=value instanceof String[] && "DATE".equals(((String[])value)[1]);
                String javaTime=JAVA_TIME_TYPES.get(f.getDescriptor());
                if(conversion!=null) ctx.error(cls,"@Temporal cannot be combined with @Convert: "+pf.fieldName);
                else if(!"Ljava/util/Date;".equals(f.getDescriptor()) && javaTime==null) ctx.error(cls,"@Temporal requires a java.util.Date, Instant, LocalDate or LocalDateTime field: "+pf.fieldName);
                else if(f.getAnnotation(ID_DESC)!=null || pf.version || ec.embeddedId!=null && pf.fieldName.startsWith(ec.embeddedId+".")) ctx.error(cls,"Identifier and version fields cannot be @Temporal: "+pf.fieldName);
                // A LocalDate has no time to keep and the other two have no
                // single day to be: the type already says which column it is.
                else if(javaTime!=null && day!="LocalDate".equals(javaTime)) ctx.error(cls,"@Temporal("+(day?"DATE":"TIMESTAMP")+") does not hold a java.time."+javaTime+": "+pf.fieldName);
                else {
                    pf.converter=javaTime==null?"com.codename1.impl.orm.TemporalConverter."+(day?"Day":"Timestamp")
                            :"com.codename1.impl.orm.JavaTimeConverter."+javaTime+(day?"Day":"Timestamp");
                    pf.domainType=javaTime==null?"java.util.Date":"java.time."+javaTime;
                    pf.kind=PropertyTypeKind.scalar("java.lang.String");
                    pf.temporal=day?1:2;
                }
            } else if(conversion==null && JAVA_TIME_TYPES.containsKey(f.getDescriptor())) {
                // java.time takes Date's portable default, a number in an integer
                // column, through a built-in converter: an Instant reads what a
                // long or a Date of milliseconds wrote.
                String javaTime=JAVA_TIME_TYPES.get(f.getDescriptor());
                if(f.getAnnotation(ID_DESC)!=null || ec.embeddedId!=null && pf.fieldName.startsWith(ec.embeddedId+".")) { ctx.error(cls,"Identifier fields cannot be java.time values: "+pf.fieldName);continue; }
                else if(pf.version) { ctx.error(cls,"Version fields cannot be java.time values: "+pf.fieldName);continue; }
                else {
                    pf.converter="com.codename1.impl.orm.JavaTimeConverter."+javaTime+("LocalDate".equals(javaTime)?"EpochDay":"Millis");
                    pf.domainType="java.time."+javaTime;
                    pf.kind=PropertyTypeKind.scalar("java.lang.Long");
                }
            }
            // A java.time field with no converter by now was refused above; it
            // must not go on to be reported again as a relationship.
            if(pf.converter==null && JAVA_TIME_TYPES.containsKey(f.getDescriptor())) continue;
            // A Property holds its value through generated accessors that know
            // only the scalar types; a converter has no hook there.
            if(pf.kind.kind==PropertyTypeKind.Kind.PROPERTY && pf.kind.elementBinaryName!=null && pf.kind.elementBinaryName.startsWith("java.time.")) {
                ctx.error(cls,"A Property of "+pf.kind.elementBinaryName+" is not supported; declare a plain java.time field instead: "+pf.fieldName);
                continue;
            }
            AnnotatedClass enumClass = pf.kind.kind == PropertyTypeKind.Kind.REFERENCE ? findType(pf.kind.binaryName,ctx) : null;
            if (pf.kind.kind == PropertyTypeKind.Kind.REFERENCE && enumClass != null && enumClass.isEnum())
                pf.kind = PropertyTypeKind.enumType(pf.kind.binaryName);
            if (pf.kind.kind == PropertyTypeKind.Kind.REFERENCE
                    || pf.kind.kind == PropertyTypeKind.Kind.LIST
                    || pf.kind.kind == PropertyTypeKind.Kind.LIST_PROPERTY) {
                // Relationships are out of scope for v1; flag once and move on.
                ctx.error(cls, "@Entity field " + ec.binaryName + "." + f.getName()
                        + " maps to a nested object or list; relationships are not yet "
                        + "supported. Use @DbTransient and persist the foreign key manually.");
                continue;
            }
            if (pf.kind.kind == PropertyTypeKind.Kind.UNSUPPORTED) {
                ctx.error(cls, "@Entity field " + ec.binaryName + "." + f.getName()
                        + " has an unsupported type (descriptor " + f.getDescriptor() + ")");
                continue;
            }
            if (ec.record && pf.kind.kind == PropertyTypeKind.Kind.PROPERTY) {
                ctx.error(cls, "@Entity record " + ec.binaryName + " declares the Property "
                        + f.getName() + ". A Property is a mutable holder, which is what a "
                        + "record is there to avoid; declare the value's own type.");
                continue;
            }
            if (backend && pf.kind.kind == PropertyTypeKind.Kind.PROPERTY) {
                // Property lives in com.codename1.properties, which is part of
                // the client core and not of the server runtime. Saying so here
                // beats a generated class that does not compile.
                ctx.error(cls, "@Entity field " + ec.binaryName + "." + f.getName()
                        + " is a Property, which the server-side runtime does not have. "
                        + "Use a plain field for an entity a backend module stores.");
                continue;
            }
            AnnotationValues col = f.getAnnotation(COLUMN_DESC);
            pf.unique=col!=null && col.getBoolOrDefault("unique",false);
            String colName = null;
            String colType = null;
            boolean nullable = true;
            if (col != null) {
                colName = unquoteName(col.getString("name"));
                colType = col.getString("type");
                nullable = col.getBoolOrDefault("nullable", true);
                pf.insertable = col.getBoolOrDefault("insertable", true);
                pf.updatable = col.getBoolOrDefault("updatable", true);
                String collation = col.getString("collation");
                if (collation != null && collation.length() > 0) {
                    if (!collationName(collation)) {
                        // Spliced into DDL as it is.
                        ctx.error(cls, "@Column(collation) must be letters, digits, underscores and hyphens: "
                                + pf.fieldName + " declares \"" + collation + "\"");
                    }
                    pf.collation = collation;
                }
                if ((!pf.insertable || !pf.updatable) && (f.getAnnotation(ID_DESC) != null || pf.version)) {
                    ctx.error(cls, "@Column(insertable/updatable=false) cannot be used on an @Id or @Version field: " + pf.fieldName);
                }
            }
            pf.columnName = (colName == null || colName.length() == 0) ? physical(pf.fieldName)
                    : physical(fieldPath.prefix)+colName;
            pf.sqlType = (colType == null || colType.length() == 0) ? defaultSqlType(pf.kind) : colType;
            // The EXPLICIT type, separately: the client flavour needs a type for
            // every column and defaults it to SQLite's, while the backend one
            // needs to know whether the developer named one at all -- a column
            // with no @Column(type) is typed by the dialect, which is what keeps
            // the entity portable.
            pf.explicitSqlType = (colType == null || colType.length() == 0) ? null : colType;
            // An explicit type wins over the @Temporal one in the DDL and the
            // schema report alike, so a BIGINT here would be created and
            // accepted while the converter writes ISO text into it.
            if (pf.temporal != 0 && pf.explicitSqlType != null && !holdsTemporal(pf.explicitSqlType,pf.temporal))
                ctx.error(cls,"@Column(type=\""+pf.explicitSqlType+"\") does not hold a @Temporal("
                        +(pf.temporal==1?"DATE":"TIMESTAMP")+") value: "+pf.fieldName);
            pf.nullable = nullable;

            pf.dialectKind = dialectKind(pf.kind);
            if (pf.dialectKind == KIND_BOOLEAN && colType != null
                    && colType.trim().matches("(?i)BOOL(?:EAN)?(?:\\s.*|\\(.*)?")) {
                ctx.error(cls,"Boolean mappings use numeric storage; native BOOL/BOOLEAN declarations are not supported: "+pf.fieldName);
            }
            pf.boxed = isBoxed(pf.kind);
            if (pf.tenant) {
                // The tenant is a String identifier: the session writes it into
                // SQL as a validated literal and compares it with equals.
                if (!"java.lang.String".equals(pf.javaType)) {
                    ctx.error(cls, "@TenantId requires a String field: " + pf.fieldName);
                }
                if (f.getAnnotation(ID_DESC) != null || pf.version) {
                    ctx.error(cls, "@TenantId cannot also be @Id or @Version: " + pf.fieldName);
                }
                if (pf.embeddedParent.length() > 0) {
                    ctx.error(cls, "@TenantId cannot be declared inside an embeddable: " + pf.fieldName);
                }
                for (PersistedField previous : ec.fields) {
                    if (previous.tenant) ctx.error(cls, "An entity can have only one @TenantId field");
                }
                pf.nullable = false;
            }
            if (pf.version) {
                if (pf.kind.kind != PropertyTypeKind.Kind.INT && pf.kind.kind != PropertyTypeKind.Kind.LONG) {
                    ctx.error(cls, "@Version requires an int or long field: " + pf.fieldName);
                }
                if (f.getAnnotation(ID_DESC) != null) ctx.error(cls, "@Version cannot also be @Id: " + pf.fieldName);
                for (PersistedField previous : ec.fields) {
                    if (previous.version) ctx.error(cls, "An entity can have only one @Version field");
                }
                pf.nullable = false;
            }
            if (backend && isJavaPrimitive(pf)) {
                // A PRIMITIVE CANNOT HOLD NULL, so the column it is stored in
                // must not allow one: a nullable column read into an int gave
                // the field 0 where the row held nothing, and the two are the
                // same bits to everything downstream. Declared here rather than
                // only refused on the way in, so the database enforces it too.
                //
                // Backend only. The client flavour writes a SQLite schema that
                // already exists in shipped applications, and CREATE TABLE IF
                // NOT EXISTS would leave those alone while new installs got a
                // different one -- a split worth making on its own and not as a
                // side effect of this.
                if (col != null && col.getBoolOrDefault("nullable", false)) {
                    ctx.error(cls, "@Entity field " + ec.binaryName + "." + f.getName()
                            + " is a primitive and is marked @Column(nullable=true), which "
                            + "cannot both be true: a primitive has no null to read. Declare "
                            + "the field as its boxed type.");
                    continue;
                }
                pf.nullable = false;
            }

            if (backend && pf.kind.kind == PropertyTypeKind.Kind.CHAR
                    && pf.explicitSqlType != null) {
                // A char is stored as its UTF-16 CODE UNIT, in an integer
                // column, so the value bound for 'x' is 120. Declared onto a
                // text column -- @Column(type = "CHAR(1)") is the natural way to
                // meet an existing schema -- PostgreSQL then refuses 120 as too
                // long for CHAR(1) and MySQL truncates or refuses it. The write
                // and the declaration would disagree.
                //
                // Refused rather than guessed at: deciding whether an arbitrary
                // type string is textual means parsing CHAR(1), VARCHAR(4),
                // TEXT, citext and whatever else three dialects accept, and
                // being wrong there writes the wrong shape into a column that
                // takes it. The same reasoning refuses @Column(type) on a
                // generated key above.
                //
                // Values.asCodeUnitObject still READS text, which is not
                // inconsistent: a table this ORM did not create can have a
                // CHAR(1) where the entity has a char, and reading it is the one
                // direction that can be done unambiguously.
                ctx.error(cls, "@Entity field " + ec.binaryName + "." + f.getName()
                        + " is a char and declares @Column(type=\"" + pf.explicitSqlType
                        + "\"). A char is stored as its UTF-16 code unit in an integer "
                        + "column, so a text type here would be written a number. Drop the "
                        + "type, or declare the field as a String to store one-character "
                        + "text.");
                continue;
            }

            if (backend && tooLongForAnEngine(pf.columnName)) {
                ctx.error(cls, "@Entity field " + ec.binaryName + "." + f.getName()
                        + " maps to a column named '" + pf.columnName + "', which is "
                        + utf8Length(pf.columnName) + " bytes. MySQL refuses an identifier "
                        + "over 64 and PostgreSQL silently TRUNCATES past 63, so the name "
                        + "has to fit in " + MAX_IDENTIFIER_BYTES + ".");
                continue;
            }

            if(fieldPath.prefix.length()>0 && (col==null || col.getBoolOrDefault("nullable",true))) pf.nullable=true;
            AnnotationValues idAnn = f.getAnnotation(ID_DESC);
            if (idAnn != null || (ec.embeddedId!=null && pf.fieldName.startsWith(ec.embeddedId+"."))) {
                pf.isId = true;
                pf.autoIncrement = idAnn!=null && idAnn.getBoolOrDefault("autoIncrement", true);
                AnnotationValues generator=f.getAnnotation("Lcom/codename1/annotations/db/GeneratedValue;");
                if(generator!=null) {
                    Object strategy=generator.get("strategy");
                    String name=strategy instanceof String[]?((String[])strategy)[1]:"IDENTITY";
                    ec.generation="UUID".equals(name)?1:"SEQUENCE".equals(name)?2:"TABLE".equals(name)?3:0;
                    ec.generator=generator.getStringOrDefault("generator","");
                    if(ec.generator.length()==0) ec.generator=ec.tableName+"_"+pf.columnName;
                    pf.autoIncrement=ec.generation==0;
                    if(ec.generation==1 && pf.kind.kind!=PropertyTypeKind.Kind.STRING) ctx.error(cls,"UUID generation requires a String identifier");
                    if(ec.generation>1 && pf.kind.kind!=PropertyTypeKind.Kind.INT && pf.kind.kind!=PropertyTypeKind.Kind.LONG)
                        ctx.error(cls,"Sequence/table generation requires an int or long identifier");
                }
                if (backend && pf.autoIncrement && !isGeneratableKey(pf.kind)) {
                    // A DATABASE COUNTS. Every other type fails somewhere the
                    // build cannot see: a String key is refused by SQLite, whose
                    // AUTOINCREMENT is legal only after INTEGER PRIMARY KEY; a
                    // byte[] one commits the insert and then throws reading the
                    // generated Long back; a boolean one turns every key into
                    // true, so the first row's id is 1 and every later update and
                    // delete targets it.
                    ctx.error(cls, "@Id on " + ec.binaryName + "." + f.getName()
                            + " is autoIncrement and the field is " + pf.kind.binaryName
                            + "; a database generates integer keys, and wide enough ones. "
                            + "Use int or long (or their boxed forms) -- byte and short run "
                            + "out after 127 and 32,767 rows and the key then narrows to a "
                            + "negative number -- or @Id(autoIncrement = false) and assign "
                            + "the key yourself.");
                }
                if (backend && pf.autoIncrement && pf.explicitSqlType != null) {
                    // A GENERATED KEY'S TYPE IS THE DIALECT'S, and the three
                    // spell it differently enough that an explicit one cannot be
                    // written through: SQLite's AUTOINCREMENT is legal only after
                    // the exact words INTEGER PRIMARY KEY -- that is what makes
                    // the column a rowid alias -- while PostgreSQL wants
                    // GENERATED BY DEFAULT AS IDENTITY and MySQL AUTO_INCREMENT.
                    // Splicing BIGINT UNSIGNED into those produces a syntax error
                    // on one engine and a different schema on another. Refused
                    // here rather than discarded in Table.declaration, which is
                    // what happened before and left @Column(type) quietly broken
                    // on exactly one column. An ASSIGNED key keeps its declared
                    // type, because there nothing else has to agree with it.
                    ctx.error(cls, "@Id on " + ec.binaryName + "." + f.getName()
                            + " is autoIncrement and declares @Column(type=\""
                            + pf.explicitSqlType + "\"). A generated key's column type is "
                            + "the engine's to choose, and the three spell it differently. "
                            + "Drop the type, or use @Id(autoIncrement = false) and assign "
                            + "the key yourself, where the type is honoured.");
                }
                if (backend && !pf.autoIncrement && pf.dialectKind == KIND_BLOB) {
                    // And a blob is not a key on MySQL at all: it indexes one
                    // only by a prefix whose length it has to be given, so the
                    // generated CREATE TABLE is refused there and accepted by the
                    // other two. The same entity would build in development and
                    // fail in production.
                    ctx.error(cls, "@Id on " + ec.binaryName + "." + f.getName()
                            + " is a byte[], which MySQL cannot make a primary key without "
                            + "a prefix length. Use a String or an integer key.");
                }
                if(ec.idField==null) ec.idField=pf;
                ec.idFields.add(pf);pf.nullable=false;
            }
            ec.fields.add(pf);
        }

        if (ec.idField == null) {
            ctx.error(cls, "@Entity " + ec.binaryName + " requires at least one @Id field");
            return;
        }
        if(ec.idFields.size()>1) for(PersistedField field:ec.idFields) {
            if(field.autoIncrement || ec.generation!=0) ctx.error(cls,"Composite identifiers must be assigned; use @Id(autoIncrement=false)");
            if(field.dialectKind==KIND_BLOB) ctx.error(cls,"Composite identifiers cannot contain binary components: "+field.fieldName);
        }
        int sortKeys=0;
        for(PersistedField field:ec.fields) {
            if(!field.sortKey) continue;
            sortKeys++;
            if(!field.isId) ctx.error(cls,"@SortKey marks an identifier column; "+field.fieldName+" is not one");
        }
        if(sortKeys>1) ctx.error(cls,"An entity can have only one @SortKey");
        for(PersistedField field:ec.fields) {
            if(field.searchField && ec.searchIndex==null) ctx.error(cls,"@SearchField "+field.fieldName+" needs @Searchable on "+ec.binaryName);
        }
        checkSynced(ctx,cls,ec);
        if(sortKeys>0 && ec.idFields.size()!=2) {
            // A document store keys an item by a partition key and at most one
            // sort key, so the pair is the whole identifier or it cannot be stored.
            ctx.error(cls,"@SortKey requires an identifier of exactly two columns: "+ec.binaryName);
        }
        // TWO FIELDS, ONE COLUMN. Every statement then names the column twice:
        // the CREATE TABLE is refused for a duplicate column, and against a
        // schema somebody else created -- where the ORM creates nothing -- a read
        // loads the same value into both fields and a write stores whichever the
        // generated order put last. Caught here, where both field names can be
        // said out loud.
        for (int i = 0; i < ec.fields.size(); i++) {
            for (int j = i + 1; j < ec.fields.size(); j++) {
                PersistedField a = ec.fields.get(i);
                PersistedField b = ec.fields.get(j);
                // IGNORING CASE: SQLite and MySQL treat "name" and "NAME" as
                // one column even quoted, while PostgreSQL keeps them apart, so
                // a mapping only PostgreSQL accepts is not portable and the
                // strictest engine decides. equalsIgnoreCase is locale
                // independent; toLowerCase is not.
                if (a.columnName.equalsIgnoreCase(b.columnName)) {
                    ctx.error(cls, "@Entity " + ec.binaryName + " maps both " + a.fieldName
                            + " and " + b.fieldName + " to the column '" + a.columnName
                            + "'. Give one of them a @Column(name) of its own, or mark it "
                            + "@DbTransient.");
                }
            }
        }
        accepted.put(ec.binaryName, ec);
    }

    @Override
    public void finish(ProcessorContext ctx) throws ProcessingException {
        removeStaleRepositories(ctx);
        resolveAndValidate(ctx);
        if (ctx.hasErrors()) return;
        generate(ctx);
    }

    /// Set by [#analyze]: the pass reads and validates, and touches nothing on
    /// disk -- no stale overlay or repository is removed, nothing is generated.
    private boolean analysisOnly;

    /// Runs the whole mapping pass over `ctx`'s class index the way the build
    /// does, without writing anything, and answers what it decided.
    ///
    /// This is what the database studio (`codenameone-db-model`) reads, so the
    /// tool and the build share ONE interpretation of the annotations: a second
    /// reader would drift, and an agent told "the mapping is valid" by the tool
    /// would then meet a build that disagrees. The errors the build would
    /// raise are in `ctx.getErrors()` afterwards, those of repository methods
    /// included. One kind is missing: the build has the runtime parse each JPQL
    /// `@Query` over the models it just compiled, and there are none here.
    public OrmMappingSnapshot analyze(ProcessorContext ctx, boolean serverSide) throws ProcessingException {
        analysisOnly = true;
        try {
            setBackendFlavour(serverSide);
            start(ctx);
            for (AnnotatedClass cls : ctx.getClassIndex().values()) {
                boolean relevant = false;
                for (String descriptor : DESCRIPTORS) {
                    if (cls.getClassAnnotation(descriptor) != null) { relevant = true; break; }
                }
                if (!relevant) {
                    for (MethodInfo method : cls.getMethods()) {
                        for (String annotation : REPOSITORY_METHOD_ANNOTATIONS) {
                            if (method.getAnnotation(RepositoryGenerator.PREFIX + annotation + ";") != null) relevant = true;
                        }
                    }
                }
                if (relevant) processClass(cls, ctx);
            }
            resolveAndValidate(ctx);
            List<String[]> queries = new ArrayList<String[]>();
            for (AnnotatedClass repository : repositories) {
                List<String[]> statements = new ArrayList<String[]>();
                try {
                    RepositoryGenerator.generate(repository, accepted, statements);
                } catch (IllegalArgumentException error) {
                    ctx.error(repository.getBinaryName() + ": " + error.getMessage());
                }
                for (String[] statement : checkNative(ctx, statements)) {
                    queries.add(new String[]{repository.getBinaryName(), statement[0], statement[1]});
                }
            }
            return OrmMappingSnapshot.of(accepted.values(), backend, queries);
        } finally {
            analysisOnly = false;
        }
    }

    /// Refuses native SQL that writes to a `@Synced` table, which would not be
    /// sent. Answers the statements in JPQL.
    private List<String[]> checkNative(ProcessorContext ctx, List<String[]> statements) {
        Map<String, String> synced = new LinkedHashMap<String, String>();
        for (EntityClass ec : accepted.values()) if (ec.syncName != null) synced.put(ec.tableName, ec.binaryName);
        List<String[]> result = new ArrayList<String[]>();
        for (String[] statement : statements) {
            if (statement[2] != null) {
                result.add(statement);
                continue;
            }
            try {
                com.codename1.impl.orm.SessionImpl.checkNativeTarget(statement[1].trim(), synced);
            } catch (com.codename1.orm.session.PersistenceException error) {
                ctx.error(statement[0] + ": " + error.getMessage() + " -- in \"" + statement[1] + "\"");
            }
        }
        return result;
    }

    private void resolveAndValidate(ProcessorContext ctx) throws ProcessingException {
        {
            // BEFORE the emptiness check, because the entities need not be in
            // this module at all. An entity is the one class both halves of an
            // application own, so the natural place for it is a module the app
            // and the server both depend on -- and then the backend module's own
            // compiled classes hold none of them.
            scanClasspathEntities(ctx);
        }
        resolveRelations(ctx);
        for(EntityClass entity:accepted.values()) for(PersistedField field:entity.fields) field.declaredRequired=!field.nullable;
        resolveHierarchies(ctx);
        // Resolve the complete mapping before deciding whether a client entity
        // requires managed state. Legacy DAO-only mappings keep their validation.
        if(!backend) for(EntityClass entity:accepted.values()) if(OrmEnhancer.needsState(entity)) {
            for(PersistedField field:entity.idFields) if(field.autoIncrement && !isGeneratableKey(field.kind)) {
                ctx.error("Identity generation requires int or long identifiers (or their boxed/property forms) in managed client mappings: "
                        +entity.binaryName+"."+field.fieldName+". Use @Id(autoIncrement=false) for an assigned key.");
            }
        }
        validateRequiredIdentityCycles(ctx);
        for(EntityClass entity:accepted.values()) {
            Set<String> fields=new LinkedHashSet<String>(),columns=new LinkedHashSet<String>(),indexNames=new LinkedHashSet<String>();
            for(PersistedField field:entity.fields) {
                if(!fields.add(field.fieldName)) ctx.error("Duplicate persistent Java path on "+entity.binaryName+": "+field.fieldName);
                if(!columns.add(field.columnName.toLowerCase(java.util.Locale.ROOT))) ctx.error("Duplicate column on "+entity.binaryName+": "+field.columnName);
            }
            for(AnnotationValues index:entity.indexes) {
                String name=index.getStringOrDefault("name","");
                if(name.length()>0 && (tooLongForAnEngine(name) || !indexNames.add(name.toLowerCase(java.util.Locale.ROOT)))) ctx.error("Invalid or duplicate index name: "+name);
                Object indexed=index.get("fields");
                if(!(indexed instanceof List) || ((List)indexed).isEmpty()) ctx.error("Index needs mapped fields: "+name);
                else for(Object field:(List)indexed) if(!fields.contains(field)) ctx.error("Unknown index field: "+field);
            }
        }
        Map<String,String> schemaTables=new LinkedHashMap<String,String>(),schemaIndexes=new LinkedHashMap<String,String>();
        boolean tableGenerators=false;
        for(EntityClass entity:accepted.values()) {
            String owner=entity.hierarchyRoot==null?entity.binaryName:entity.hierarchyRoot;
            claimSchemaName(schemaTables,entity.tableName,owner,ctx);
            tableGenerators|=entity.generation>1;
            for(PersistedField field:entity.fields) if(backend && tooLongForAnEngine(field.columnName)) ctx.error("Column name exceeds the portable limit: "+field.columnName);
        }
        for(EntityClass entity:accepted.values()) for(RelationField relation:entity.relations) if(relation.many && relation.mappedBy.length()==0) {
            String owner=(entity.hierarchyRoot==null?entity.binaryName:entity.hierarchyRoot)+"."+relation.field;
            claimSchemaName(schemaTables,relation.table,owner,ctx);
            Set<String> columns=new LinkedHashSet<String>();
            List<String> physical=new ArrayList<String>();
            for(PersistedField key:entity.idFields) physical.add(relation.ownerColumn+(entity.idFields.size()==1?"":"_"+key.columnName));
            if(relation.element) {
                physical.add(relation.targetColumn);if(relation.orderColumn.length()>0) physical.add(relation.orderColumn);if(relation.mapKey.length()>0) physical.add(relation.mapKey);
            } else {
                EntityClass target=accepted.get(relation.target);
                if(target!=null) for(PersistedField key:target.idFields) physical.add(relation.targetColumn+(target.idFields.size()==1?"":"_"+key.columnName));
                if(relation.orderColumn.length()>0) physical.add(relation.orderColumn);
            }
            for(String column:physical) if(column.length()==0 || !columns.add(column.toLowerCase(java.util.Locale.ROOT)) || backend && tooLongForAnEngine(column)) ctx.error("Invalid or duplicate collection column: "+owner+"."+column);
        }
        // Runtime creates indexes once per physical table, including all three
        // implicit sources: unique columns, owning to-one FKs and join tables.
        Set<String> indexedTables=new LinkedHashSet<String>(),indexedCollections=new LinkedHashSet<String>();
        for(EntityClass entity:accepted.values()) {
            if(indexedTables.add(entity.tableName.toLowerCase(java.util.Locale.ROOT)))
                claimEntityIndexes(schemaIndexes,entity,ctx);
            for(RelationField relation:entity.relations) if(relation.many && !relation.element && relation.mappedBy.length()==0
                    && indexedCollections.add(relation.table.toLowerCase(java.util.Locale.ROOT))) {
                EntityClass target=accepted.get(relation.target);
                if(target!=null) claimIndex(schemaIndexes,"",relation.unique,relation.table,
                        joinColumnNames(relation.targetColumn,target),ctx);
            }
        }
        if(tableGenerators && schemaTables.containsKey("cn1_orm_sequences")) ctx.error("cn1_orm_sequences is reserved for identifier generation");
        for(String name:schemaIndexes.keySet()) {
            if(schemaTables.containsKey(name) || tableGenerators && "cn1_orm_sequences".equals(name))
                ctx.error("Index name conflicts with table: "+name);
        }
        if (ctx.getAttribute(SYNCED_ENTITY) != null) {
            // Of the device and of the server, see SyncStore, FileStore and SyncLog.
            Set<String> names = new LinkedHashSet<String>(schemaTables.keySet());
            names.addAll(schemaIndexes.keySet());
            for (EntityClass entity : accepted.values()) if (entity.generation == 2) names.add(entity.generator.toLowerCase(java.util.Locale.ROOT));
            for (String name : names) if (name.startsWith("cn1_sync_")) ctx.error("Names that begin with cn1_sync_ are reserved for the tables of sync: " + name);
        }
        for(EntityClass entity:accepted.values()) if(entity.generation==2) {
            String name=entity.generator.toLowerCase(java.util.Locale.ROOT);
            if(tooLongForAnEngine(entity.generator)) ctx.error("Sequence name exceeds the portable limit: "+entity.generator);
            if(schemaTables.containsKey(name) || schemaIndexes.containsKey(name) || "cn1_orm_sequences".equals(name))
                ctx.error("Sequence name conflicts with schema object: "+entity.generator);
        }
    }

    private void generate(ProcessorContext ctx) throws ProcessingException {
        // The migration scripts ride the same bootstrap the daos do: it is the one
        // generated class every build path already knows how to find and invoke, so
        // a project with scripts and no entity still gets one.
        java.util.List<MigrationGenerator.Item> migrations = MigrationGenerator.scan(ctx, backend);
        MigrationGenerator.addJava(ctx, migrations, javaMigrations);
        if (ctx.hasErrors()) return;
        // A set the module did not write but its server applies: the security tables,
        // asked for with cn1.security.schema.enabled=true. It is a migration set to run
        // like the module's own, so the goals get their entry point for it alone too.
        boolean librarySets = backend && BackendSettings.securitySchema(ctx);
        if (migrations.isEmpty()) {
            removeStaleMigrations(ctx, accepted.isEmpty(), librarySets);
        }
        Map<String, String> sources = new LinkedHashMap<String, String>();
        if (backend && (!migrations.isEmpty() || librarySets)) {
            sources.put(MigrationGenerator.BACKEND_CLI_BINARY,
                    MigrationGenerator.cliSource(librarySets, !migrations.isEmpty()));
        }
        java.util.List<String[]> statements = new java.util.ArrayList<String[]>();
        for (AnnotatedClass repository : repositories) {
            try {
                String name = repository.getBinaryName() + "Cn1Repository";
                if (!wouldReplaceAnExistingClass(name, "repository for " + repository.getBinaryName(), ctx)) {
                    sources.put(name, RepositoryGenerator.generate(repository, accepted, statements));
                }
            } catch (IllegalArgumentException error) {
                ctx.error(repository.getBinaryName() + ": " + error.getMessage());
            }
        }
        statements = checkNative(ctx, statements);
        if (ctx.hasErrors()) return;
        if (accepted.isEmpty() && migrations.isEmpty()) {
            removeAStaleBootstrap(ctx);
            if (!sources.isEmpty()) {
                compileGenerated(ctx, sources);
                ctx.getLog().info("cn1: generated " + MigrationGenerator.BACKEND_CLI_BINARY
                        + " for the migration sets this module's server applies");
            }
            return;
        }

        if (!migrations.isEmpty()) {
            sources.put(MigrationGenerator.binaryName(backend), MigrationGenerator.source(migrations, backend));
        }
        for (EntityClass ec : accepted.values()) {
            if (backend && wouldReplaceAnExistingClass(ec.daoBinaryName,
                    "dao for " + ec.binaryName, ctx)) {
                continue;
            }
            sources.put(ec.daoBinaryName,
                    ec.hierarchyRoot!=null?generateHierarchyRegistration(ec,backend):backend ? generateBackendDaoSource(ec) : generateDaoSource(ec));
            sources.put(ec.binaryName + (backend ? "Cn1BackendModel" : "Cn1Model"), generateModelSource(ec, backend));
            // A record entity's builder is not written here: the application's
            // own code names it, so the annotation processor writes it while
            // javac compiles that code (codenameone-annotation-processor).
        }
        if (ctx.hasErrors()) return;
        // THE BOOTSTRAP IS NOT CHECKED, and the difference from the daos above
        // is whose namespace the name sits in. A dao is named after the
        // developer's entity and lands in the developer's package, so
        // NoteCn1BackendDao is a name they could reasonably have chosen and a
        // collision there is theirs. The bootstrap has a fixed name in `cn1app`,
        // a package this processor generates into and nothing else does -- a
        // class there is squatting on a reserved name, not colliding with one.
        //
        // And checking it costs something real: target/classes from a build
        // before the marker existed holds an unmarked bootstrap, so the check
        // would fail the first build after an upgrade with a message telling the
        // developer to rename a class they never wrote. It carries the marker
        // regardless, which is what makes its provenance readable.
        sources.put(backend ? BACKEND_BOOTSTRAP_BINARY : BOOTSTRAP_BINARY,
                generateBootstrapSource(accepted.values(), repositories, backend, !migrations.isEmpty()));
        java.io.File stubs = null;
        try {
            stubs = OrmEnhancer.publicStubs(accepted, ctx);
            compileGenerated(ctx, sources, stubs);
        } catch (IOException ioe) {
            throw new ProcessingException("Could not prepare the entity classes for the generated "
                    + "dao sources: " + ioe.getMessage(), ioe);
        } finally {
            if (stubs != null) {
                try {
                    org.apache.commons.io.FileUtils.deleteDirectory(stubs);
                } catch (IOException ignored) {
                    // A temporary directory left behind is not worth failing the build over.
                }
            }
        }
        try {
            OrmEnhancer.enhance(accepted, ctx);
        } catch (IOException ioe) {
            throw new ProcessingException("Could not compile generated dao sources: "
                    + ioe.getMessage(), ioe);
        }
        // Every JPQL @Query is parsed here, by the runtime's parser over the
        // models just compiled, so a statement the server would reject fails
        // the build naming its method instead of failing the first request.
        java.util.List<String> modelClasses = new java.util.ArrayList<String>();
        for (EntityClass ec : accepted.values()) {
            modelClasses.add(ec.binaryName + (backend ? "Cn1BackendModel" : "Cn1Model"));
        }
        JpqlBuildCheck.check(ctx, modelClasses, statements);
        ctx.getLog().info("cn1: generated " + accepted.size() + " @Entity "
                + (backend ? "server-side " : "") + "dao(s) + "
                + (backend ? BACKEND_BOOTSTRAP_BINARY : BOOTSTRAP_BINARY)
                + (migrations.isEmpty() ? "" : " + " + migrations.size() + " migration(s) in "
                        + MigrationGenerator.binaryName(backend)));
    }

    /// Compiles generated sources into the module's output directory.
    private static void compileGenerated(ProcessorContext ctx, Map<String, String> sources)
            throws ProcessingException {
        compileGenerated(ctx, sources, null);
    }

    /// @param stubs a directory of entity classes with their persistent fields
    ///     made public, searched before everything else; null when none needed one.
    private static void compileGenerated(ProcessorContext ctx, Map<String, String> sources,
            java.io.File stubs) throws ProcessingException {
        try {
            java.util.List<java.io.File> cp = new java.util.ArrayList<java.io.File>();
            cp.add(ctx.getOutputClassDir());
            // AND THE COMPILE CLASSPATH. The dao names its entity, and the entity
            // need not be in this module: a class both halves of an application
            // share lives in a module both depend on, and then it is only ever on
            // the classpath. With the output directory alone the generated source
            // failed to compile on "cannot find symbol" naming the entity.
            for (String element : ctx.getCompileClasspath()) {
                cp.add(new java.io.File(element));
            }
            if (stubs != null) {
                JavaSourceCompiler.compileAgainst(java.util.Collections.singletonList(stubs),
                        sources, ctx.getOutputClassDir(), cp);
            } else {
                JavaSourceCompiler.compile(sources, ctx.getOutputClassDir(), cp);
            }
        } catch (IOException ioe) {
            throw new ProcessingException("Could not compile generated dao sources: "
                    + ioe.getMessage(), ioe);
        }
    }

    // ---------------------------------------------------------------
    // Source generation
    // ---------------------------------------------------------------

    private AnnotatedClass findType(String binary,ProcessorContext ctx) {
        String internal=binary.replace('.','/');AnnotatedClass found=ctx.lookup(internal);
        if(found!=null && !dependencyOverlays.contains(binary)) return found;
        for(String path:ctx.getCompileClasspath()) {
            File file=new File(path);
            try {
                if(file.isDirectory()) {
                    File type=new File(file,internal+".class");
                    if(type.isFile()) {
                        InputStream in=new java.io.FileInputStream(type);
                        try { return ClassScanner.readClass(in,type); } finally { in.close(); }
                    }
                } else if(file.isFile()) {
                    ZipFile zip=new ZipFile(file);
                    try { ZipEntry entry=zip.getEntry(internal+".class");if(entry!=null) return readEntry(zip,entry,file,ctx); }
                    finally { zip.close(); }
                }
            } catch(IOException error) { ctx.error("Cannot inspect "+binary+": "+error.getMessage()); }
            catch(ProcessingException error) { ctx.error("Cannot inspect "+binary+": "+error.getMessage()); }
        }
        return null;
    }

    private void claimSchemaName(Map<String,String> names,String name,String owner,ProcessorContext ctx) {
        if(name.length()==0 || backend && tooLongForAnEngine(name)) { ctx.error("Invalid schema name: "+name);return; }
        String previous=names.put(name.toLowerCase(java.util.Locale.ROOT),owner);
        if(previous!=null && !previous.equals(owner)) ctx.error("Schema name '"+name+"' is shared by "+previous+" and "+owner);
    }

    private List<String> joinColumnNames(String prefix,EntityClass target) {
        List<String> columns=new ArrayList<String>();
        for(PersistedField key:target.idFields) columns.add(prefix+(target.idFields.size()==1?"":"_"+key.columnName));
        return columns;
    }

    private void claimEntityIndexes(Map<String,String> names,EntityClass entity,ProcessorContext ctx) {
        for(RelationField relation:entity.relations) if(relation.column>=0) {
            EntityClass target=accepted.get(relation.target);
            if(target!=null) {
                List<String> columns=new ArrayList<String>();
                for(int i=0;i<target.idFields.size();i++) columns.add(entity.fields.get(relation.column+i).columnName);
                claimIndex(names,"",relation.unique,entity.tableName,columns,ctx);
            }
        }
        for(AnnotationValues index:entity.indexes) {
            Object fields=index.get("fields");
            if(!(fields instanceof List)) continue;
            List<String> columns=new ArrayList<String>();
            for(Object name:(List)fields) {
                for(PersistedField field:entity.fields) if(field.fieldName.equals(name)) { columns.add(field.columnName);break; }
            }
            // Invalid field references have already been reported above.
            if(columns.isEmpty() || columns.size()!=((List)fields).size()) continue;
            claimIndex(names,index.getStringOrDefault("name",""),index.getBoolOrDefault("unique",false),entity.tableName,columns,ctx);
        }
        for(PersistedField field:entity.fields) if(field.unique)
            claimIndex(names,"",true,entity.tableName,java.util.Collections.singletonList(field.columnName),ctx);
    }

    private void claimIndex(Map<String,String> names,String name,boolean unique,String table,List<String> columns,ProcessorContext ctx) {
        if(name.length()==0) {
            // Keep identical to SessionImpl.constraintName, using physical SQL
            // columns (including every composite-key component), not Java paths.
            StringBuilder key=new StringBuilder(table);
            for(String column:columns) key.append('/').append(column);
            name="cn1_"+(unique?"unique":"index")+"_"+Integer.toHexString(key.toString().hashCode());
        }
        String previous=names.put(name.toLowerCase(java.util.Locale.ROOT),table);
        if(tooLongForAnEngine(name) || previous!=null) ctx.error("Invalid or duplicate index name: "+name);
    }

    /// The callback candidates of an entity, inherited first; `owners` receives
    /// the internal name of the class that declares each one.
    private List<MethodInfo> persistentMethods(AnnotatedClass cls,ProcessorContext ctx,Map<MethodInfo,String> owners) {
        List<MethodInfo> result=new ArrayList<MethodInfo>();
        String parent=cls.getSuperInternalName();
        if(parent!=null && !"java/lang/Object".equals(parent)) {
            AnnotatedClass base=findType(parent.replace('/','.'),ctx);
            if(base!=null && (base.getClassAnnotation("Lcom/codename1/annotations/db/MappedSuperclass;")!=null || base.getClassAnnotation(ENTITY_DESC)!=null))
                result.addAll(persistentMethods(base,ctx,owners));
        }
        Set<String> events=new LinkedHashSet<String>();
        for(MethodInfo method:cls.getMethods()) {
            for(int i=result.size()-1;i>=0;i--) if(result.get(i).getName().equals(method.getName()) && result.get(i).getDescriptor().equals(method.getDescriptor())
                    && overridable(result.get(i),owners.get(result.get(i)),cls.getInternalName())) result.remove(i);
            for(String annotation:method.getAnnotations().keySet()) {
                if(annotation.matches("Lcom/codename1/annotations/db/(PrePersist|PostPersist|PreUpdate|PostUpdate|PreRemove|PostRemove|PostLoad);"))
                    if(!events.add(annotation)) ctx.error(cls,"Duplicate lifecycle callback: "+annotation);
            }
            result.add(method);
            owners.put(method,cls.getInternalName());
        }
        return result;
    }

    /// Whether a subclass method of the same name and descriptor overrides an
    /// inherited one. A private method is never overridden, and a
    /// package-private one only from its own package; such an inherited
    /// callback still runs beside the subclass method.
    private static boolean overridable(MethodInfo inherited,String declaringInternal,String subclassInternal) {
        if(inherited.isPrivate()) return false;
        if(inherited.isPublic() || inherited.isProtected()) return true;
        return packageOf(declaringInternal.replace('/','.')).equals(packageOf(subclassInternal.replace('/','.')));
    }

    private List<FieldPath> persistentFields(AnnotatedClass cls,EntityClass entity,ProcessorContext ctx,
                                             String prefix,Set<String> visiting) {
        List<FieldPath> result=new ArrayList<FieldPath>();
        if(!visiting.add(cls.getBinaryName())) { ctx.error("Recursive embedded value: "+cls.getBinaryName());return result; }
        String parent=cls.getSuperInternalName();
        if(parent!=null && !"java/lang/Object".equals(parent)) {
            AnnotatedClass base=findType(parent.replace('/','.'),ctx);
            if(base!=null && (base.getClassAnnotation("Lcom/codename1/annotations/db/MappedSuperclass;")!=null || base.getClassAnnotation(ENTITY_DESC)!=null))
                result.addAll(persistentFields(base,entity,ctx,prefix,visiting));
        }
        for(FieldInfo field:cls.getFields()) {
            String path=prefix+field.getName();
            for(FieldPath inherited:result) {
                // Every inherited field in the list is persistent now that access
                // does not decide it, so hiding any of them is the same conflict:
                // two fields claiming one attribute name and one column.
                if(!inherited.declaringType.equals(cls.getBinaryName())
                        && (inherited.path.equals(path) || inherited.path.startsWith(path+"."))) {
                    ctx.error("Hidden inherited persistent field: "+cls.getBinaryName()+"."+path);
                }
            }
            // Every component of a record is private and final, and persistent.
            if(!(cls.isRecord() && isRecordComponent(field)) && !isPersistentCandidate(field)) {
                if(field.getAnnotation(SYNCED_FILE_DESC)!=null) ctx.error(cls,syncedFile(entity,path));
                continue;
            }
            if(field.getAnnotation("Lcom/codename1/annotations/db/Embedded;")!=null || field.getAnnotation("Lcom/codename1/annotations/db/EmbeddedId;")!=null) {
                if(field.getAnnotation("Lcom/codename1/annotations/db/EmbeddedId;")!=null) {
                    if(entity.embeddedId!=null) ctx.error("Multiple embedded identifiers");
                    entity.embeddedId=path;
                }
                if(field.getAnnotation("Lcom/codename1/backend/annotations/SearchField;")!=null) {
                    // The value is stored as its own columns; marking the holder
                    // would otherwise be dropped and every column indexed.
                    ctx.error("@SearchField goes on the fields of the @Embeddable, not on the embedded value: "+path);
                }
                if(field.getAnnotation(SYNCED_FILE_DESC)!=null) ctx.error(cls,syncedFile(entity,path));
                if(field.isFinal() && !cls.isRecord()) { ctx.error("Embedded field must be writable: "+path);continue; }
                String type=org.objectweb.asm.Type.getType(field.getDescriptor()).getClassName();
                AnnotatedClass embedded=findType(type,ctx);
                if(embedded!=null && entity.record!=embedded.isRecord()) {
                    // A record is never written, so the value it holds must not
                    // be writable either: a copy shares it with the record it was
                    // made from, and changing it through one would change both.
                    ctx.error(entity.record?"An embedded value in a record entity is an @Embeddable record: "+path
                            :"An @Embeddable record is held by a record entity: "+path);continue;
                }
                if(embedded==null || embedded.getClassAnnotation("Lcom/codename1/annotations/db/Embeddable;")==null
                        || !embedded.isRecord() && !hasPublicNoArgConstructor(embedded)) { ctx.error("Embedded value requires @Embeddable and a public no-arg constructor: "+path);continue; }
                if(embedded.isRecord() && path.indexOf('$')>=0) {
                    // The generated stand-ins are named after the path with a `$`
                    // between its parts; a `$` in a name could give two paths one.
                    ctx.error("An embedded record component name cannot contain '$': "+path);continue;
                }
                entity.embedded.put(path,type);
                if(embedded.isRecord()) {
                    List<String[]> components=new ArrayList<String[]>();
                    for(FieldInfo component:embedded.getFields()) {
                        if(component.isStatic()) continue;
                        if(component.getName().indexOf('$')>=0) ctx.error("An embedded record component name cannot contain '$': "+path+"."+component.getName());
                        String generic=genericSourceType(component.getSignature());
                        components.add(new String[] {component.getName(), generic!=null?generic
                                :sourceType(org.objectweb.asm.Type.getType(component.getDescriptor()))});
                    }
                    entity.embeddedComponents.put(path,components);
                } else hide(entity,cls,field);
                for(FieldPath nested:persistentFields(embedded,entity,ctx,path+".",visiting)) result.add(new FieldPath(nested.field,nested.path,nested.prefix,cls.getBinaryName(),nested.owner));
            } else result.add(new FieldPath(field,path,prefix,cls.getBinaryName(),cls.getBinaryName()));
        }
        visiting.remove(cls.getBinaryName());return result;
    }

    /// The table or column name a Java name gets when the developer names none.
    ///
    /// On the BACKEND it is Spring Boot's physical naming
    /// (CamelCaseToUnderscoresNamingStrategy): dots become underscores, an
    /// underscore goes before an upper case letter that sits between a lower case
    /// letter or digit and another lower case letter or digit, and the whole is
    /// lower cased. So `fareCents` is `fare_cents`, `RideEvent` is `ride_event`,
    /// an embedded `home.zipCode` is `home_zip_code`, and an acronym such as
    /// `userID` stays one word, `userid`. A server developer expects the schema
    /// Spring would have made, and an explicit `@Column(name)` or
    /// `@Entity(table)` still wins.
    ///
    /// The CLIENT keeps the Java name, dots made underscores. Applications already
    /// ship SQLite files whose columns are named after their fields, and
    /// `CREATE TABLE IF NOT EXISTS` would leave those tables alone while the
    /// generated SQL went looking for columns they do not have.
    ///
    /// There is no switch back to the Java names on the backend. The backend is
    /// a technology preview that follows Spring Boot, and a mode that kept the
    /// old names would keep a default that was wrong; a schema made with them
    /// keeps working by naming its tables and columns with `@Entity(table)` and
    /// `@Column(name)`.
    String physical(String name) {
        String flat=name.replace('.','_');
        return backend ? snakeCase(flat) : flat;
    }

    /// Spring's algorithm character for character, Character classes included,
    /// so that a name gets the column it would get under Spring.
    static String snakeCase(String name) {
        StringBuilder out=new StringBuilder(name.length()+8);
        for(int i=0;i<name.length();i++) {
            char c=name.charAt(i);
            if(i>0 && i+1<name.length() && Character.isUpperCase(c)
                    && lowerOrDigit(name.charAt(i-1)) && lowerOrDigit(name.charAt(i+1)))
                out.append('_');
            out.append(c);
        }
        return out.toString().toLowerCase(java.util.Locale.ROOT);
    }

    /// Whether a `@Column(collation)` name is safe to splice into DDL. A
    /// hyphen is allowed for ICU names (`und-x-icu`); such a name is emitted
    /// quoted.
    static boolean collationName(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-')) {
                return false;
            }
        }
        return name.length() > 0;
    }
    /// The java.time field types the ORM maps, by descriptor, to the simple name
    /// JavaTimeConverter's nested converters start with.
    private static final java.util.Map<String,String> JAVA_TIME_TYPES=new java.util.HashMap<String,String>();
    static {
        JAVA_TIME_TYPES.put("Ljava/time/Instant;","Instant");
        JAVA_TIME_TYPES.put("Ljava/time/LocalDate;","LocalDate");
        JAVA_TIME_TYPES.put("Ljava/time/LocalDateTime;","LocalDateTime");
    }

    /// Whether a declared column type holds a @Temporal value of the given kind
    /// (1 DATE, 2 TIMESTAMP), at millisecond precision. TEXT holds either: SQLite has no date type and
    /// schemas written for it declare their dates as TEXT. Mirrors SessionImpl's
    /// check of an existing column.
    static boolean holdsTemporal(String type,int temporal) {
        String token=type.trim().toLowerCase(java.util.Locale.ROOT).split("[\\s(]",2)[0];
        if("text".equals(token)) return true;
        if(temporal==1) return "date".equals(token);
        if(!"timestamp".equals(token) && !"timestamptz".equals(token) && !"datetime".equals(token)) return false;
        // The converter writes milliseconds. A coarser type -- MySQL's DATETIME
        // keeps none -- is the developer's explicit choice to lose them, as
        // Hibernate allows, and the engine rounds on write.
        return true;
    }

    private static boolean lowerOrDigit(char c) { return Character.isLowerCase(c) || Character.isDigit(c); }

    /// THE JPA RULE: every field that is not static and not transient is
    /// persistent, whatever its access. `@DbTransient` and the Java `transient`
    /// modifier both opt a field out; so does being synthetic, which covers an
    /// inner class's `this$0` and anything a compiler or this build adds.
    ///
    /// A non-public FINAL field that carries no mapping annotation is skipped
    /// too, rather than refused. It has to be assigned by every constructor,
    /// including the public no-argument one an entity must have, so it holds a
    /// constant or a helper -- a Property entity's PropertyIndex is the case in
    /// this tree -- and never a row's state. A final field that IS annotated,
    /// or a public one, is still refused as unwritable by the caller.
    private static boolean isRecordComponent(FieldInfo field) {
        return !field.isStatic() && !field.isSynthetic() && field.getAnnotation(DB_TRANSIENT_DESC)==null;
    }

    private static boolean isPersistentCandidate(FieldInfo field) {
        if(field.isStatic() || field.isTransient() || field.isSynthetic()
                || field.getAnnotation(DB_TRANSIENT_DESC)!=null) return false;
        if(!field.isPublic() && field.isFinal() && !hasMappingAnnotation(field)) return false;
        return true;
    }

    private static boolean hasMappingAnnotation(FieldInfo field) {
        for(String annotation:field.getAnnotations().keySet()) {
            if(annotation.startsWith("Lcom/codename1/annotations/db/") || annotation.equals(ID_DESC)
                    || annotation.equals(COLUMN_DESC)) return true;
        }
        return false;
    }

    /// Records a non-public field for the accessor weaving; see
    /// EntityClass#hiddenFields.
    private static void hide(EntityClass entity,AnnotatedClass declaring,FieldInfo field) {
        hide(entity,declaring.getInternalName(),field);
    }

    /// Records a non-public lifecycle callback for the accessor weaving; see
    /// EntityClass#hiddenCallbacks.
    private static void hideCallback(EntityClass entity,String declaringInternal,MethodInfo method) {
        for(String[] existing:entity.hiddenCallbacks) {
            if(existing[0].equals(declaringInternal) && existing[1].equals(method.getName())) return;
        }
        entity.hiddenCallbacks.add(new String[] {declaringInternal,method.getName(),
                method.isPrivate()?"private":"virtual"});
    }

    private static void hide(EntityClass entity,String declaringInternal,FieldInfo field) {
        if(field.isPublic()) return;
        for(String[] existing:entity.hiddenFields) {
            if(existing[0].equals(declaringInternal) && existing[1].equals(field.getName())) return;
        }
        entity.hiddenFields.add(new String[] {declaringInternal,field.getName(),field.getDescriptor()});
    }

    private RelationField relation(FieldInfo field, EntityClass owner, ProcessorContext ctx) {
        String prefix="Lcom/codename1/annotations/db/";
        AnnotationValues annotation=null; String kind=null;
        for(String candidate:new String[]{"ManyToOne","OneToOne","OneToMany","ManyToMany","ElementCollection"}) {
            AnnotationValues value=field.getAnnotation(prefix+candidate+";");
            if(value!=null) {
                if(annotation!=null) ctx.error("Multiple relationship annotations on "+owner.binaryName+"."+field.getName());
                annotation=value;kind=candidate;
            }
        }
        if(annotation==null) return null;
        if(field.isFinal() && !owner.record) ctx.error("Relationship fields must be writable: "+owner.binaryName+"."+field.getName());
        RelationField relation=new RelationField(); relation.field=field.getName();relation.descriptor=field.getDescriptor();
        boolean ref=REF_DESCRIPTOR.equals(field.getDescriptor()),optional="Ljava/util/Optional;".equals(field.getDescriptor());
        if(owner.record) {
            // A record cannot be written after it is built, so it holds what the
            // session fills in: a Ref (read on first use) or an Optional (read
            // with the row) for a to-one, a session list or set for a to-many.
            boolean many=kind.endsWith("ToMany") || "ElementCollection".equals(kind);
            if(many) {
                if(!"Ljava/util/List;".equals(field.getDescriptor()) && !"Ljava/util/Set;".equals(field.getDescriptor()))
                    ctx.error("A record's to-many relationship is a List or a Set: "+owner.binaryName+"."+field.getName());
                relation.holder="Ljava/util/Set;".equals(field.getDescriptor())?"set":"list";
            } else if(ref || optional) {
                relation.holder=ref?"ref":"optional";
            } else {
                ctx.error("A record's to-one relationship is a Ref<T>, read on first use, or an Optional<T>, read with the row: "
                        +owner.binaryName+"."+field.getName());
            }
        } else if(ref) {
            ctx.error("Ref<T> holds a record's relationship; a class holds the entity itself: "+owner.binaryName+"."+field.getName());
        }
        relation.element="ElementCollection".equals(kind);relation.many=relation.element || kind.endsWith("ToMany");relation.unique="OneToOne".equals(kind) || "OneToMany".equals(kind);relation.kind=kind;
        relation.mappedBy=annotation.getStringOrDefault("mappedBy","");
        AnnotationValues mapKey=field.getAnnotation(prefix+"MapKey;"),orderColumn=field.getAnnotation(prefix+"OrderColumn;"),orderBy=field.getAnnotation(prefix+"OrderBy;");
        relation.mapKey=mapKey==null?"":mapKey.getStringOrDefault("name","");
        relation.orderColumn=orderColumn==null?"":orderColumn.getStringOrDefault("name","list_position");
        if(orderColumn!=null && relation.orderColumn.length()==0) relation.orderColumn="list_position";
        relation.orderBy=orderBy==null?"":orderBy.getStringOrDefault("value","");
        boolean map="Ljava/util/Map;".equals(field.getDescriptor());
        if(relation.element) {
            AnnotationValues keyColumn=field.getAnnotation(prefix+"MapKeyColumn;");
            if(map) { relation.mapKey=keyColumn==null?"map_key":keyColumn.getStringOrDefault("name","map_key");if(relation.mapKey.length()==0) relation.mapKey="map_key"; }
            Object position=annotation.get("positionColumn");
            if(position instanceof String) {
                if(orderColumn!=null) ctx.error("Choose OrderColumn or ElementCollection.positionColumn: "+relation.field);
                relation.orderColumn=unquoteName((String)position);
                if(relation.orderColumn.length()==0 && !"Ljava/util/Set;".equals(field.getDescriptor()))
                    ctx.error("Only a Set element collection can omit its position column: "+relation.field);
            } else if(relation.orderColumn.length()==0) relation.orderColumn="element_position";
            if(relation.orderBy.length()>0 || mapKey!=null) ctx.error("Scalar elements use OrderColumn/MapKeyColumn: "+relation.field);
        }
        if(map && relation.mapKey.length()==0) ctx.error("Map relationships require @MapKey(name=...): "+relation.field);
        if(!map && mapKey!=null) ctx.error("MapKey requires a Map field: "+relation.field);
        if(orderColumn!=null && (!"Ljava/util/List;".equals(field.getDescriptor()) || relation.mappedBy.length()>0)) ctx.error("OrderColumn requires an owning List with a join table: "+relation.field);
        if(orderColumn!=null && orderBy!=null) ctx.error("Choose OrderBy or OrderColumn: "+relation.field);
        if(!relation.many && (mapKey!=null || orderColumn!=null || orderBy!=null)) ctx.error("Collection metadata requires a to-many relationship");
        // Owning lists need an occurrence key even without explicit ordering;
        // an owner/target primary key cannot store repeated links.
        if(relation.many && !relation.element && relation.mappedBy.length()==0
                && "Ljava/util/List;".equals(field.getDescriptor()) && relation.orderColumn.length()==0)
            relation.orderColumn="list_position";
        relation.orphan=annotation.getBoolOrDefault("orphanRemoval",false);
        if(("ManyToMany".equals(kind) || "ManyToOne".equals(kind)) && relation.orphan)
            ctx.error("orphanRemoval requires OneToOne or OneToMany: "+owner.binaryName+"."+relation.field);
        if("ManyToOne".equals(kind) && relation.mappedBy.length()>0) ctx.error("ManyToOne must own its join column");
        relation.lazy=relation.many || "ref".equals(relation.holder);
        Object fetch=annotation.get("fetch");if(fetch instanceof String[]) relation.lazy="LAZY".equals(((String[])fetch)[1]);
        if("optional".equals(relation.holder) && relation.lazy)
            ctx.error("An Optional is read with the row; a lazy to-one is a Ref<T>: "+owner.binaryName+"."+relation.field);
        Object cascades=annotation.get("cascade");
        if(cascades instanceof List) for(Object cascade:(List)cascades) {
            String op=((String[])cascade)[1];
            if("ALL".equals(op)) relation.cascade=31;
            else if("PERSIST".equals(op)) relation.cascade|=1;
            else if("MERGE".equals(op)) relation.cascade|=2;
            else if("REMOVE".equals(op)) relation.cascade|=4;
            else if("REFRESH".equals(op)) relation.cascade|=8;
            else if("DETACH".equals(op)) relation.cascade|=16;
        }
        relation.target=org.objectweb.asm.Type.getType(field.getDescriptor()).getClassName();
        if(ref || optional) {
            String signature=field.getSignature();
            int start=signature==null?-1:signature.indexOf("<L");
            int end=start<0?-1:signature.indexOf(';',start);
            if(start<0 || end<0 || signature.indexOf('<',start+1)>=0 && signature.indexOf('<',start+1)<end)
                ctx.error("Relationship needs a concrete entity type: "+owner.binaryName+"."+relation.field);
            else relation.target=signature.substring(start+2,end).replace('/','.');
        }
        if(relation.many) {
            String signature=field.getSignature();
            int start=signature==null?-1:signature.indexOf("<L");
            int end=start<0?-1:signature.indexOf(';',start);
            if(start<0 || end<0) ctx.error("Relationship needs a concrete collection element type: "+owner.binaryName+"."+relation.field);
            else {
                if(map) { relation.mapKeyType=signature.substring(start+2,end).replace('/','.');start=end;end=signature.indexOf(';',start+2); }
                if(end<0) ctx.error("Map requires a concrete entity value type: "+relation.field);
                else relation.target=signature.substring(start+2,end).replace('/','.');
            }
            if(!"Ljava/util/List;".equals(field.getDescriptor()) && !"Ljava/util/Set;".equals(field.getDescriptor()) && !map)
                ctx.error("Relationship collection must use List, Set or Map: "+owner.binaryName+"."+relation.field);
        }
        // A positionless set keys its rows by the value. SQL compares floating
        // point numerically, so 0.0 and -0.0 -- two members of a Java Set -- are
        // one key and the second insert fails as a duplicate.
        if(relation.element && relation.orderColumn.length()==0 && relation.mapKey.length()==0
                && ("java.lang.Double".equals(relation.target) || "java.lang.Float".equals(relation.target)))
            ctx.error("A Set of "+relation.target+" needs its position column, since its values cannot key the table: "+relation.field);
        AnnotationValues join=field.getAnnotation(prefix+"JoinColumn;");
        String joinDefault=physical(relation.field)+"_id";
        relation.columnName=join==null?joinDefault:unquoteName(join.getStringOrDefault("name",joinDefault));
        if(relation.columnName.length()==0) relation.columnName=joinDefault;
        relation.nullable=annotation.getBoolOrDefault("optional",true) && (join==null || join.getBoolOrDefault("nullable",true));
        AnnotationValues table=field.getAnnotation(prefix+"JoinTable;");
        String tableDefault=owner.tableName+"_"+physical(relation.field);
        relation.table=table==null?tableDefault:unquoteName(table.getStringOrDefault("name",tableDefault));
        relation.ownerColumn=table==null?"owner_id":unquoteName(table.getStringOrDefault("joinColumn","owner_id"));
        relation.targetColumn=table==null?"target_id":unquoteName(table.getStringOrDefault("inverseJoinColumn","target_id"));
        if(relation.table.length()==0) relation.table=tableDefault;
        if(relation.ownerColumn.length()==0) relation.ownerColumn="owner_id";
        if(relation.targetColumn.length()==0) relation.targetColumn="target_id";
        if(relation.mappedBy.length()>0 && (join!=null || table!=null)) ctx.error("Inverse associations must not declare join columns or tables: "+relation.field);
        if(relation.many && join!=null) ctx.error("Use mappedBy or JoinTable for a to-many association: "+relation.field);
        if(!relation.many && table!=null) ctx.error("To-one associations use JoinColumn: "+relation.field);
        if(relation.element) {
            relation.targetColumn=unquoteName(annotation.getStringOrDefault("column","element_value"));
            if(relation.targetColumn.length()==0) relation.targetColumn="element_value";
            String owning=unquoteName(annotation.getStringOrDefault("joinColumn",""));
            if(owning.length()>0) {
                if(table!=null && table.getStringOrDefault("joinColumn","").length()>0)
                    ctx.error("Choose JoinTable.joinColumn or ElementCollection.joinColumn: "+relation.field);
                relation.ownerColumn=owning;
            }
            relation.elementType=annotation.getStringOrDefault("type","");
            if(map && (field.getSignature()==null || !field.getSignature().contains("<Ljava/lang/String;"))) ctx.error("Scalar maps require String keys: "+relation.field);
            PropertyTypeKind scalar=PropertyTypeKind.scalar(relation.target);
            if(scalar.kind==PropertyTypeKind.Kind.UNSUPPORTED || scalar.kind==PropertyTypeKind.Kind.BYTE_ARRAY) ctx.error("ElementCollection requires a supported scalar value: "+relation.target);
        }
        return relation;
    }

    /// Unwraps a name quoted Hibernate style, in one pair of backticks or of
    /// double quotes. The runtime quotes every identifier itself, so the quotes
    /// would otherwise become part of the name and never match the column.
    static String unquoteName(String name) {
        if(name==null || name.length()<3) return name;
        char first=name.charAt(0);
        if((first=='`' || first=='"') && name.charAt(name.length()-1)==first) return name.substring(1,name.length()-1);
        return name;
    }

    private static String boxedDomainType(String type) {
        String[] primitive={"boolean","byte","short","int","long","float","double","char"};
        String[] boxed={"Boolean","Byte","Short","Integer","Long","Float","Double","Character"};
        for(int i=0;i<primitive.length;i++) if(primitive[i].equals(type)) return "java.lang."+boxed[i];
        return type;
    }

    private void resolveRelations(ProcessorContext ctx) {
        for(EntityClass owner:accepted.values()) for(RelationField relation:owner.relations) {
            if(relation.element) continue;
            EntityClass target=accepted.get(relation.target);
            if(target==null) { ctx.error("Relationship target is not an available @Entity: "+relation.target);continue; }
            if(relation.mapKey.length()>0) {
                boolean found=false;for(PersistedField field:target.fields) if(field.fieldName.equals(relation.mapKey) && field.relation==null) {
                    found=true;
                    String domain=field.kind.kind==PropertyTypeKind.Kind.PROPERTY?field.kind.elementBinaryName:field.javaType;
                    if(!relation.mapKeyType.equals(boxedDomainType(domain))) ctx.error("MapKey generic must match target domain type: "+relation.field);
                }
                if(!found) ctx.error("MapKey must name a target basic field: "+relation.mapKey);
            }
            if(relation.orderBy.length()>0) for(String clause:relation.orderBy.split(",")) {
                String[] parts=clause.trim().split("\\s+");boolean found=false;
                for(PersistedField field:target.fields) if(field.fieldName.equals(parts[0])) found=true;
                if(!found || parts.length>2 || parts.length==2 && !"ASC".equalsIgnoreCase(parts[1]) && !"DESC".equalsIgnoreCase(parts[1])) ctx.error("Invalid OrderBy: "+clause);
            }
            if(relation.mappedBy.length()>0) {
                RelationField inverse=null;
                for(RelationField candidate:target.relations) if(candidate.field.equals(relation.mappedBy)) inverse=candidate;
                if(inverse==null || accepted.get(inverse.target)==null || !descends(owner,accepted.get(inverse.target)) || inverse.mappedBy.length()>0
                    || !("OneToMany".equals(relation.kind)?"ManyToOne":relation.kind).equals(inverse.kind))
                    ctx.error("Invalid mappedBy for "+owner.binaryName+"."+relation.field);
            } else if(!relation.many) {
                relation.column=owner.fields.size();
                for(int part=0;part<target.idFields.size();part++) {
                    PersistedField key=target.idFields.get(part);
                    PersistedField fk=new PersistedField();
                    fk.declaringType=relation.declaringType;
                    fk.fieldName=relation.field+(target.idFields.size()==1?"":"."+key.fieldName);
                    fk.columnName=relation.columnName+(target.idFields.size()==1?"":"_"+key.columnName);
                    fk.kind=key.kind;fk.dialectKind=key.dialectKind;fk.boxed=key.boxed;fk.sqlType=key.sqlType;
                    fk.explicitSqlType=key.explicitSqlType;fk.nullable=relation.nullable;fk.relation=relation;fk.relationPart=part;
                    fk.record=owner.record;
                    owner.fields.add(fk);
                }
            }
        }
    }

    private boolean descends(EntityClass child,EntityClass ancestor) {
        EntityClass current=child;
        while(current!=null) {
            if(current==ancestor) return true;
            current=current.parent==null?null:accepted.get(current.parent.replace('/','.'));
        }
        return false;
    }
    private void validateRequiredIdentityCycles(ProcessorContext ctx) {
        for(EntityClass entity:accepted.values()) {
            if(entity.idFields.size()==1 && entity.idFields.get(0).autoIncrement
                    && hasRequiredPath(entity,entity,new LinkedHashSet<EntityClass>())) {
                ctx.error("Required relationship cycle with identity-generated keys: "+entity.binaryName
                    +". Use preallocated identifiers or make a link nullable.");
            }
        }
    }

    private boolean hasRequiredPath(EntityClass current,EntityClass goal,Set<EntityClass> visited) {
        if(!visited.add(current)) return false;
        for(RelationField relation:current.relations) {
            // Use the actual foreign-key nullability after hierarchy resolution.
            if(relation.column<0 || current.fields.get(relation.column).nullable) continue;
            EntityClass target=accepted.get(relation.target);
            if(target==null) continue;
            for(EntityClass candidate:accepted.values()) {
                if(!descends(candidate,target)) continue;
                if(candidate==goal || hasRequiredPath(candidate,goal,visited)) return true;
            }
        }
        return false;
    }

    private void resolveHierarchies(ProcessorContext ctx) {
        for(EntityClass root:accepted.values()) {
            AnnotatedClass definition=findType(root.binaryName,ctx);
            AnnotationValues inheritance=definition.getClassAnnotation("Lcom/codename1/annotations/db/Inheritance;");
            if(inheritance==null) continue;
            if(root.parent!=null && accepted.containsKey(root.parent.replace('/','.'))) { ctx.error("Inheritance must be declared on the entity root: "+root.binaryName);continue; }
            String discriminator=inheritance.getStringOrDefault("discriminatorColumn","entity_type");
            List<EntityClass> family=new ArrayList<EntityClass>();family.add(root);
            for(EntityClass child:accepted.values()) if(child!=root && descends(child,root)) family.add(child);
            Map<String,PersistedField> fields=new LinkedHashMap<String,PersistedField>();Map<String,RelationField> relations=new LinkedHashMap<String,RelationField>();
            Set<String> values=new LinkedHashSet<String>();List<AnnotationValues> inheritedIndexes=new ArrayList<AnnotationValues>();
            for(EntityClass member:family) {
                inheritedIndexes.addAll(member.indexes);member.hierarchyRoot=root.binaryName;member.tableName=root.tableName;
                member.generation=root.generation;member.generator=root.generator;
                AnnotationValues tag=findType(member.binaryName,ctx).getClassAnnotation("Lcom/codename1/annotations/db/DiscriminatorValue;");
                member.discriminatorValue=tag==null?member.simpleName:tag.getStringOrDefault("value",member.simpleName);
                if(!member.discriminatorValue.matches("[A-Za-z0-9_$]{1,63}") || !values.add(member.discriminatorValue)) ctx.error("Invalid or duplicate discriminator: "+member.discriminatorValue);
                for(PersistedField field:member.fields) {
                    if(member!=root && (field.isId || field.version || field.tenant)) {
                        boolean inherited=false;
                        for(PersistedField rootField:root.fields) {
                            if(rootField.fieldName.equals(field.fieldName) && rootField.declaringType.equals(field.declaringType)
                                    && rootField.isId==field.isId && rootField.version==field.version && rootField.tenant==field.tenant) inherited=true;
                        }
                        if(!inherited) ctx.error("Identifier, version and tenant fields must be declared on or inherited by the hierarchy root: "+field.declaringType+"."+field.fieldName);
                    }
                    PersistedField prior=fields.get(field.fieldName);
                    if(prior==null) {
                        if(member!=root && !field.isId && !field.version && !field.tenant) field.nullable=true;
                        fields.put(field.fieldName,field);
                    } else if(!prior.declaringType.equals(field.declaringType)) ctx.error("Hidden inherited persistent field: "+member.binaryName+"."+field.fieldName);
                }
                for(RelationField relation:member.relations) {
                    RelationField prior=relations.get(relation.field);
                    if(prior==null) relations.put(relation.field,relation);
                    else if(!prior.declaringType.equals(relation.declaringType))
                        ctx.error("Conflicting inherited relationship: "+prior.declaringType+"."+relation.field+" and "+relation.declaringType+"."+relation.field);
                }
            }
            if(fields.containsKey("__cn1_discriminator")) {
                ctx.error("Reserved persistent field name: __cn1_discriminator");continue;
            }
            PersistedField tag=new PersistedField();tag.fieldName="__cn1_discriminator";tag.columnName=discriminator;
            tag.kind=PropertyTypeKind.scalar("java.lang.String");tag.dialectKind=KIND_TEXT;tag.sqlType="TEXT";tag.discriminator=true;
            fields.put(tag.fieldName,tag);
            List<PersistedField> all=new ArrayList<PersistedField>(fields.values());
            int index=0;for(RelationField relation:relations.values()) {
                relation.index=index++;relation.column=-1;
                for(int i=0;i<all.size();i++) if(all.get(i).relation!=null && all.get(i).relation.field.equals(relation.field)) {
                    if(relation.column<0) relation.column=i;all.get(i).relation=relation;
                }
            }
            for(EntityClass member:family) for(EntityClass candidate:family) if(descends(candidate,member)) {
                for(PersistedField field:candidate.fields) member.queryFields.add(field.fieldName);
                for(RelationField relation:candidate.relations) member.queryRelations.add(relation.field);
            }
            for(EntityClass member:family) {
                member.fields.clear();member.fields.addAll(all);member.relations.clear();member.relations.addAll(relations.values());member.indexes.clear();member.indexes.addAll(inheritedIndexes);
                for(EntityClass descendant:family) if(!descendant.abstractClass && descends(descendant,member)) member.discriminators.add(descendant.discriminatorValue);
            }
        }
        for(EntityClass member:accepted.values()) if(member.hierarchyRoot==null && (member.abstractClass || member.parent!=null && accepted.containsKey(member.parent.replace('/','.'))))
            ctx.error("Entity inheritance requires @Inheritance on the root: "+member.binaryName);
        Map<String, String> synced = new LinkedHashMap<String, String>();
        for (EntityClass member : accepted.values()) if (member.syncName != null) {
            String other = synced.put(member.syncName, member.binaryName);
            checkSynced(ctx, member);
            ctx.setAttribute(SYNCED_ENTITY, member.binaryName);
            if (other != null) ctx.error("Two @Synced entities are called " + member.syncName + ", and devices and server know them by that name: "
                    + other + " and " + member.binaryName);
        }
    }
    private static String syncedFile(EntityClass ec, String field) {
        return "@SyncedFile applies to a String field of a @Synced entity that holds the reference SyncFiles.add answers: "
                + ec.binaryName + "." + field;
    }
    /// Whether changes to a field can be added up, as [EntityModel#counter]
    /// answers for the generated model. A char, byte or short soon runs over.
    private static boolean countable(PersistedField field) {
        if (field.converter != null || field.relation != null) return false;
        PropertyTypeKind.Kind kind = field.kind.kind;
        return kind == PropertyTypeKind.Kind.INT || kind == PropertyTypeKind.Kind.LONG
                || kind == PropertyTypeKind.Kind.PROPERTY && ("java.lang.Integer".equals(field.kind.elementBinaryName)
                    || "java.lang.Long".equals(field.kind.elementBinaryName));
    }
    /// What only shows once all entities are known.
    private void checkSynced(ProcessorContext ctx, EntityClass ec) {
        if (ec.hierarchyRoot != null || ec.abstractClass) ctx.error("@Synced does not support entity inheritance: " + ec.binaryName);
        for (RelationField relation : ec.relations) {
            EntityClass target = relation.element || relation.many || relation.mappedBy.length() > 0 ? null : accepted.get(relation.target);
            if (target == null || target.syncName != null) continue;
            boolean generated = target.generation == 2 || target.generation == 3;
            for (PersistedField id : target.idFields) generated |= id.autoIncrement;
            // The number a device's database gave the row is another row's on the server.
            if (generated) ctx.error("@Synced " + ec.binaryName + "." + relation.field + " refers to " + target.binaryName
                    + ", which is not @Synced and whose identifier each database assigns by itself, so it names another row on the server."
                    + " Make that entity @Synced, or give it identifiers that are the same everywhere");
        }
    }
    private static final java.util.regex.Pattern FIXED_LENGTH = java.util.regex.Pattern.compile(
            "\\s*(NATIONAL\\s+)?(CHAR|CHARACTER|NCHAR|BPCHAR)\\s*(\\(.*)?", java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL);
    private static final java.util.regex.Pattern NO_LENGTH = java.util.regex.Pattern.compile(
            "\\s*(NATIONAL\\s+)?(N?VARCHAR2?|(CHAR|CHARACTER|NCHAR)\\s+VARYING)(\\s[^(]*)?", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern LENGTH = java.util.regex.Pattern.compile("\\(\\s*([0-9]{1,9})");
    /// Whether a column type such as VARCHAR(100) takes the reference of a file as
    /// it is. One of a fixed length answers it with blanks at the end, and VARCHAR
    /// alone holds one character on SQL Server.
    private static boolean takesReference(String type) {
        if (type == null) return true;
        java.util.regex.Matcher length = LENGTH.matcher(type);
        return !FIXED_LENGTH.matcher(type).matches() && !NO_LENGTH.matcher(type).matches() && (!length.find() || Integer.parseInt(length.group(1)) >= 80);
    }
    /// What a @Synced entity cannot be, said here rather than when a device
    /// first tries to send one.
    private static void checkSynced(ProcessorContext ctx, AnnotatedClass cls, EntityClass ec) {
        AnnotationValues synced = cls.getClassAnnotation(SYNCED_DESC);
        for (PersistedField file : ec.fields) if (file.syncFile && (synced == null || file.isId || file.converter != null
                || !"java.lang.String".equals(file.javaType))) {
            ctx.error(cls, syncedFile(ec, file.fieldName));
        } else if (file.syncFile && !takesReference(file.explicitSqlType)) {
            // A database that keeps to it would refuse the row, and SQLite does not.
            ctx.error(cls, "The reference of a @SyncedFile takes up to 80 characters, in a column of a varying length such as VARCHAR(100) or TEXT, and this one is " + file.explicitSqlType
                    + ": " + ec.binaryName + "." + file.fieldName);
        }
        if (synced == null) return;
        ec.syncName = ec.simpleName;
        // The scanner hands an enum value over as {descriptor, constant name}.
        Object conflict = synced.get("conflict");
        ec.syncClientWins = conflict instanceof String[] && "CLIENT_WINS".equals(((String[]) conflict)[1]);
        if (ec.generation == 2 || ec.generation == 3) ctx.error(cls, "@Synced " + ec.binaryName
                + " takes its identifier from a database sequence, which a device cannot reach offline. Use a String @Id(autoIncrement=false) holding a UUID, or GenerationType.UUID");
        for (PersistedField id : ec.idFields) {
            if (id.autoIncrement) ctx.error(cls, "@Synced " + ec.binaryName
                    + " lets the database assign its identifier, so two devices would create the same one. Use @Id(autoIncrement=false) on a String holding a UUID");
            String element = id.kind.kind == PropertyTypeKind.Kind.PROPERTY ? id.kind.elementBinaryName : null;
            if (id.dialectKind == KIND_BLOB || id.dialectKind == KIND_REAL || "java.lang.Double".equals(element)
                    || "java.lang.Float".equals(element)) ctx.error(cls, "@Synced " + ec.binaryName
                    + " needs a text or integer identifier: " + id.fieldName);
        }
        for (RelationField relation : ec.relations) {
            if (relation.many && (relation.mappedBy == null || relation.mappedBy.length() == 0)) ctx.error(cls, "@Synced "
                    + ec.binaryName + "." + relation.field + " is kept in a table of its own that has no entity to sync."
                    + " Make that table a @Synced entity and map this side with mappedBy");
        }
        Object counters = synced.get("counters");
        if (counters instanceof List) for (Object name : (List) counters) {
            PersistedField found = null;
            for (PersistedField field : ec.fields) if (field.fieldName.equals(name)) found = field;
            if (found == null || found.isId || found.version || !countable(found)) {
                ctx.error(cls, "@Synced counters names " + name + ", which is not an int or long field of " + ec.binaryName);
            } else ec.syncCounters.add((String) name);
        }
    }
    /// Has a device write down the edits of a synced entity. Named here and
    /// nowhere else, so an app with none carries nothing of sync. A server
    /// records its own once it has the rules, see SyncServer.open.
    private static String observeRows(EntityClass entity, boolean backend) {
        return entity.syncName == null || backend ? "" : "        com.codename1.impl.orm.Models.observeRows("
                + "new com.codename1.impl.orm.sync.SyncJournal());\n";
    }
    private static String generateHierarchyRegistration(EntityClass entity,boolean backend) {
        return (entity.packageName.length()==0?"":"package "+entity.packageName+";\n")
            +(backend?"@com.codename1.backend.annotations.Generated\n":"")
            +"public final class "+entity.daoSimpleName+" { public static void register() { com.codename1.impl.orm.Models.register(new "+entity.simpleName+(backend?"Cn1BackendModel":"Cn1Model")+"());\n    }}\n";
    }
    private static String storageConversion(String type,String value) {
        String method="java.lang.Integer".equals(type)?"asIntObject":"java.lang.Long".equals(type)?"asLongObject":
            "java.lang.Short".equals(type)?"asShortObject":"java.lang.Byte".equals(type)?"asByteObject":
            "java.lang.Double".equals(type)?"asDoubleObject":"java.lang.Float".equals(type)?"asFloatObject":
            "java.lang.Boolean".equals(type)?"asBooleanObject":"java.lang.Character".equals(type)?"asCodeUnitObject":
            "java.util.Date".equals(type)?"asDate":"byte[]".equals(type)?"asBytes":"asString";
        return "com.codename1.impl.orm.Values."+method+"("+value+")";
    }
    private static String embeddedNullCondition(String path) {
        return embeddedNullCondition(path,"e");
    }
    private static String embeddedNullCondition(String path,String instance) {
        return embeddedNullCondition(path,instance,false);
    }
    /// `record`: read through accessors, `e.home().geo()`, not fields.
    private static String embeddedNullCondition(String path,String instance,boolean record) {
        StringBuilder condition=new StringBuilder();
        int dot=path.indexOf('.');
        while(dot>=0) {
            condition.append(instance).append('.').append(accessPath(path.substring(0,dot),record)).append(" == null || ");
            dot=path.indexOf('.',dot+1);
        }
        return condition.append(instance).append('.').append(accessPath(path,record)).append(" == null").toString();
    }
    private static String accessPath(String path,boolean record) {
        return record?path.replace(".","().")+"()":path;
    }

    private static String generateModelSource(EntityClass ec, boolean backend) {
        String pkg = "com.codename1.impl.orm.";
        String simple = ec.simpleName + (backend ? "Cn1BackendModel" : "Cn1Model");
        StringBuilder sb = new StringBuilder();
        if (!ec.packageName.isEmpty()) sb.append("package ").append(ec.packageName).append(";\n");
        sb.append("public final class ").append(simple).append(" extends ").append(pkg)
          .append("EntityModel<").append(ec.binaryName).append("> {\n")
          .append("  private static final ").append(pkg).append("Attribute[] ATTRS = {\n");
        for (int i = 0; i < ec.fields.size(); i++) {
            PersistedField f = ec.fields.get(i);
            int kind = f.dialectKind;
            if (f.kind.kind == PropertyTypeKind.Kind.PROPERTY) {
                String type=f.kind.elementBinaryName;
                kind="java.lang.String".equals(type)?KIND_TEXT:
                    "java.lang.Double".equals(type) || "java.lang.Float".equals(type)?KIND_REAL:
                    "java.lang.Integer".equals(type) || "java.lang.Short".equals(type) || "java.lang.Byte".equals(type) || "java.lang.Character".equals(type)?KIND_INTEGER:KIND_BIGINT;
            }
            sb.append("    new ").append(pkg).append("Attribute(\"").append(escape(f.fieldName))
              .append("\", \"").append(escape(f.columnName)).append("\", ").append(kind)
              .append(", ").append(f.isId).append(", ").append(f.isId && f.autoIncrement)
              .append(", ").append(f.nullable).append(", ").append(f.version).append(", ")
              .append(f.explicitSqlType==null?"null":"\""+escape(f.explicitSqlType)+"\"")
              .append(f.temporal==0 && f.insertable && f.updatable && f.collation==null?"":", "+f.temporal)
              .append(f.insertable && f.updatable && f.collation==null?"":", "+f.insertable+", "+f.updatable)
              .append(f.collation==null?"":", \""+f.collation+"\"").append(")")
              .append(i + 1 < ec.fields.size() ? ",\n" : "\n");
        }
        sb.append("  };\n  public Class<").append(ec.binaryName).append("> type() { return ")
          .append(ec.binaryName).append(".class; }\n")
          .append("  public String table() { return \"").append(escape(ec.tableName)).append("\"; }\n")
          .append("  public ").append(pkg).append("Attribute[] attributes() { return ATTRS; }\n")
          .append("  public ").append(ec.binaryName).append(" create() { ").append(ec.abstractClass?"throw new IllegalStateException(\"Abstract entity\");":ec.record?"throw new UnsupportedOperationException(\"A record is built with hydrate\");":"return new "+ec.binaryName+"();").append(" }\n")
          .append("  public Object get(").append(ec.binaryName).append(" e, int index) {\n    switch(index) {\n");
        for (int i = 0; i < ec.fields.size(); i++) {
            PersistedField f = ec.fields.get(i);
            int accessStart=sb.length();
            if(f.discriminator) { sb.append("case ").append(i).append(": return \"").append(escape(ec.discriminatorValue)).append("\";\n");continue; }
            sb.append("    case ").append(i).append(": return ");
            if(!f.record && f.embeddedParent!=null && f.embeddedParent.length()>0) {
                String parent=f.embeddedParent.substring(0,f.embeddedParent.length()-1);
                sb.append(embeddedNullCondition(parent)).append(" ? null : ");
            }
            if (f.kind.kind == PropertyTypeKind.Kind.PROPERTY) {
                sb.append(pkg).append("Values.storage(e.").append(f.fieldName).append(".get())");
            }
            else emitBackendRead(sb, f);
            sb.append(";\n");
            if(ec.hierarchyRoot!=null) {
                String access=sb.substring(accessStart).replaceAll("(?<![\\w.$])e\\.",java.util.regex.Matcher.quoteReplacement("(("+f.declaringType+")(Object)e)."));sb.setLength(accessStart);
                sb.append(access.replace("return ","if(!((Object)e instanceof "+f.declaringType+")) return null; return "));
            }
        }
        sb.append("    default: throw new IllegalArgumentException(\"Unknown attribute\");\n    }\n  }\n");
        int setStart=sb.length();
        sb.append("  public void set(").append(ec.binaryName).append(" e, int index, Object value) {\n")
          .append("    try { switch(index) {\n");
        for (int i = 0; i < ec.fields.size(); i++) {
            PersistedField f = ec.fields.get(i);
            int accessStart=sb.length();
            if(f.discriminator) { sb.append("case ").append(i).append(": return;\n");continue; }
            sb.append("    case ").append(i).append(": ");
            if (f.kind.kind == PropertyTypeKind.Kind.PROPERTY) {
                String type=f.kind.elementBinaryName;
                String convert="java.lang.Integer".equals(type)?"asIntObject":"java.lang.Long".equals(type)?"asLongObject":
                    "java.lang.Short".equals(type)?"asShortObject":"java.lang.Byte".equals(type)?"asByteObject":
                    "java.lang.Double".equals(type)?"asDoubleObject":"java.lang.Float".equals(type)?"asFloatObject":
                    "java.lang.Boolean".equals(type)?"asBooleanObject":"java.lang.Character".equals(type)?"asCodeUnitObject":"java.util.Date".equals(type)?"asDate":"asString";
                sb.append("e.").append(f.fieldName).append(".set(").append(pkg).append("Values.").append(convert).append("(value));");
            } else {
                StringBuilder setter = new StringBuilder();
                emitBackendWrite(setter, f);
                sb.append(setter.toString().replace(ORM, pkg));
            }
            sb.append(" return;\n");
            if(ec.hierarchyRoot!=null) {
                String access=sb.substring(accessStart).replaceAll("(?<![\\w.$])e\\.",java.util.regex.Matcher.quoteReplacement("(("+f.declaringType+")(Object)e)."));sb.setLength(accessStart);
                sb.append(access.replace("case "+i+": ","case "+i+": if(!((Object)e instanceof "+f.declaringType+")) return; "));
            }
        }
        sb.append("    default: throw new IllegalArgumentException(\"Unknown attribute\");\n")
          .append("    }} catch(Exception ex) { throw new com.codename1.orm.session.")
          .append("PersistenceException(ex.getMessage(),ex); }\n  }\n");
        if(ec.record) {
            // The same writes, into the stand-in, and a copy built from it.
            String writes=sb.substring(setStart);sb.setLength(setStart);
            String header="  public void set("+ec.binaryName+" e, int index, Object value) {\n";
            sb.append("  public ").append(ec.binaryName).append(" with(").append(ec.binaryName).append(" r, int index, Object value) {\n")
              .append("    Fields e = Fields.of(r);\n")
              .append(writes.substring(header.length()).replace(" return;\n"," return e.build();\n"));
            sb.append("  public void set(").append(ec.binaryName).append(" e, int index, Object value) {\n")
              .append("    throw new UnsupportedOperationException(\"A record is copied with with()\");\n  }\n")
              .append("  public boolean immutable() { return true; }\n")
              .append("  public ").append(ec.binaryName).append(" hydrate(Object[] values) {\n")
              .append("    Fields e = new Fields();\n    try {\n      Object value;\n");
            for (int i = 0; i < ec.fields.size(); i++) {
                StringBuilder setter = new StringBuilder();
                emitBackendWrite(setter, ec.fields.get(i));
                sb.append("      value = values[").append(i).append("]; ").append(embeddedLeaf(ec.fields.get(i))).append(setter.toString().replace(ORM, pkg)).append('\n');
            }
            sb.append("    } catch(Exception ex) { throw new com.codename1.orm.session.PersistenceException(ex.getMessage(),ex); }\n");
            // Every relationship starts unread; the session binds the holders and
            // fills them in.
            for (RelationField relation : ec.relations) {
                sb.append("    e.").append(relation.field).append(" = ").append(
                        "ref".equals(relation.holder) ? pkg + "Refs.unloadedRef()"
                        : "set".equals(relation.holder) ? pkg + "Refs.unloadedSet()"
                        : "list".equals(relation.holder) ? pkg + "Refs.unloadedList()"
                        : "java.util.Optional.empty()").append(";\n");
            }
            sb.append("    return e.build();\n  }\n");
            emitRecordFields(sb, ec);
        }
        sb.append("public Object project(int index,Object value) { try { switch(index) {\n");
        for(int i=0;i<ec.fields.size();i++) {
            PersistedField field=ec.fields.get(i);
            if(field.relation!=null || field.discriminator) continue;
            String expression;
            if(field.kind.kind==PropertyTypeKind.Kind.PROPERTY) {
                expression=storageConversion(field.kind.elementBinaryName,"value");
            } else {
                StringBuilder setter=new StringBuilder();emitBackendWrite(setter,field);
                String assignment=setter.toString();expression=assignment.substring(assignment.indexOf(" = ")+3,assignment.length()-1);
            }
            sb.append("case ").append(i).append(": return ");
            if(field.converter==null) sb.append("value==null?null:");
            sb.append(expression.replace(ORM,pkg)).append(";\n");
        }
        sb.append("default:return super.project(index,value);}} catch(Exception error) { throw new com.codename1.orm.session.PersistenceException(\"Invalid scalar projection\",error);}}\n");
        sb.append("public Object domainValue(").append(ec.binaryName).append(" e,int index) { switch(index) {\n");
        for(int i=0;i<ec.fields.size();i++) {
            PersistedField field=ec.fields.get(i);
            if(field.relation!=null || field.discriminator) continue;
            sb.append("case ").append(i).append(": ");
            if(ec.hierarchyRoot!=null) sb.append("if(!((Object)e instanceof ").append(field.declaringType).append(")) return null; ");
            String access=ref("e",field);
            if(ec.hierarchyRoot!=null) access="(("+field.declaringType+")(Object)e)."+field.fieldName;
            sb.append("return ").append(access).append(field.kind.kind==PropertyTypeKind.Kind.PROPERTY?".get()":"").append(";\n");
        }
        sb.append("default:return get(e,index);}}\n");
        sb.append("  public ").append(pkg).append("Relationship[] relationships() { return new ")
          .append(pkg).append("Relationship[] {\n");
        for (RelationField relation : ec.relations) {
            sb.append("new ").append(pkg).append("Relationship(\"").append(escape(relation.field)).append("\", ")
              .append(relation.target).append(".class, ").append(relation.many).append(", ").append(relation.lazy)
              .append(", ").append(relation.column).append(", ").append('"').append(escape(relation.mappedBy)).append("\", ").append('"')
              .append(escape(relation.table)).append("\", ").append('"').append(escape(relation.ownerColumn)).append("\", ").append('"')
              .append(escape(relation.targetColumn)).append("\", ").append(relation.cascade).append(", ").append(relation.orphan).append(", ").append(relation.unique).append(", \"").append(escape(relation.mapKey)).append("\", \"").append(escape(relation.orderColumn)).append("\", \"").append(escape(relation.orderBy)).append("\", ").append(relation.element).append(", \"").append(escape(relation.elementType)).append("\"),\n");
        }
        if (ec.record) {
            emitRecordRelations(sb, ec, pkg);
        } else {
        sb.append("}; }\n  public Object relation(").append(ec.binaryName).append(" e, int index) { switch(index) {\n");
        for (RelationField relation : ec.relations) {
            sb.append("case ").append(relation.index).append(": return ");
            if(ec.hierarchyRoot!=null) sb.append("!((Object)e instanceof ").append(relation.declaringType).append(") ? null : ((").append(relation.declaringType).append(")(Object)e).");
            else sb.append("e.");
            sb.append(relation.field).append(";\n");
        }
        sb.append("default: throw new IllegalArgumentException(); }}\n  public void relation(").append(ec.binaryName).append(" e, int index, Object value) { switch(index) {\n");
        for (RelationField relation : ec.relations) {
            String type = org.objectweb.asm.Type.getType(relation.descriptor).getClassName();
            sb.append("case ").append(relation.index).append(": ");
            if(ec.hierarchyRoot!=null) sb.append("if(!((Object)e instanceof ").append(relation.declaringType).append(")) return; ((").append(relation.declaringType).append(")(Object)e).");
            else sb.append("e.");
            sb.append(relation.field).append(" = ");
            if ("java.util.Map".equals(type) && relation.element) sb.append("(java.util.Map)value");
            else if ("java.util.Map".equals(type)) sb.append("com.codename1.impl.orm.Models.mapBy((java.util.Collection)value,").append(relation.target).append(".class,\"").append(escape(relation.mapKey)).append("\")");
            else if ("java.util.Set".equals(type)) sb.append("value == null ? null : new java.util.LinkedHashSet((java.util.Collection)value)");
            else sb.append("(").append(type).append(")value");
            sb.append("; return;\n");
        }
        sb.append("default: throw new IllegalArgumentException(); }}\n");
        }
        if(OrmEnhancer.needsState(ec)) sb.append("  public boolean requiresSession() { return true; }\n");
        if(!ec.embedded.isEmpty() && !ec.record) {
            sb.append("  public void read(").append(ec.binaryName).append(" e,Object[] values) {\n");
            for(Map.Entry<String,String> embedded:ec.embedded.entrySet()) {
                String path=embedded.getKey();int lastDot=path.lastIndexOf('.');
                if(lastDot>=0) sb.append("if(!(").append(embeddedNullCondition(path.substring(0,lastDot))).append(")) {\n");
                sb.append("e.").append(path).append(" = (");boolean first=true;
                for(int i=0;i<ec.fields.size();i++) if(ec.fields.get(i).fieldName.startsWith(path+".")) {
                    if(!first) sb.append(" && ");first=false;sb.append("values[").append(i).append("] == null");
                }
                if(first) sb.append("true");
                sb.append(") ? null : new ").append(embedded.getValue()).append("();\n");
                if(lastDot>=0) sb.append("}\n");
            }
            for(int i=0;i<ec.fields.size();i++) {
                PersistedField field=ec.fields.get(i);
                if(field.embeddedParent!=null && field.embeddedParent.length()>0 && !ec.embedded.containsKey(field.embeddedParent.substring(0,field.embeddedParent.length()-1))) continue;
                if(field.embeddedParent!=null && field.embeddedParent.length()>0)
                    sb.append("if(!(").append(embeddedNullCondition(field.embeddedParent.substring(0,field.embeddedParent.length()-1))).append(")) ");
                sb.append("set(e,").append(i).append(",values[").append(i).append("]);\n");
            }
            sb.append("}\n");
        }
        sb.append("public ").append(pkg).append("Index[] indexes() { return new ").append(pkg).append("Index[]{");
        for(AnnotationValues index:ec.indexes) {
            sb.append("new ").append(pkg).append("Index(\"").append(escape(index.getStringOrDefault("name",""))).append("\", ")
                .append(index.getBoolOrDefault("unique",false));
            Object fields=index.get("fields");if(fields instanceof List) for(Object field:(List)fields) sb.append(",\"").append(escape((String)field)).append("\"");
            sb.append("),");
        }
        for(PersistedField field:ec.fields) if(field.unique)
            sb.append("new ").append(pkg).append("Index(\"\",true,\"").append(escape(field.fieldName)).append("\"),");
        sb.append("};}\n");
        sb.append("public String mapping(int index) { switch(index) {\n");
        for(int i=0;i<ec.fields.size();i++) {
            PersistedField field=ec.fields.get(i);
            String mapping=field.converter!=null?"converter:"+field.converter+":"+field.domainType
                :field.kind.kind==PropertyTypeKind.Kind.ENUM?"enum:"+field.kind.binaryName:null;
            if(mapping!=null) sb.append("case ").append(i).append(": return \"").append(escape(mapping)).append("\";\n");
        }
        sb.append("default:return super.mapping(index);}}\n");
        for(boolean minimum:new boolean[]{true,false}) {
            String method=minimum?"minimumIntegralValue":"maximumIntegralValue";
            sb.append("public long ").append(method).append("(int index) { switch(index) {\n");
            for(int i=0;i<ec.fields.size();i++) {
                PersistedField field=ec.fields.get(i);
                String type=field.kind.kind==PropertyTypeKind.Kind.PROPERTY?field.kind.elementBinaryName:field.kind.binaryName;
                String boxed=boxedDomainType(type);
                String range="java.lang.Byte".equals(boxed)?"Byte":"java.lang.Short".equals(boxed)?"Short":"java.lang.Character".equals(boxed)?"Character":null;
                if(range!=null) sb.append("case ").append(i).append(": return ").append(range).append(minimum?".MIN_VALUE;\n":".MAX_VALUE;\n");
            }
            sb.append("default:return super.").append(method).append("(index);}}\n");
        }
        sb.append("public boolean singlePrecision(int index) { switch(index) {\n");
        for(int i=0;i<ec.fields.size();i++) {
            PersistedField field=ec.fields.get(i);
            String type=field.kind.kind==PropertyTypeKind.Kind.PROPERTY?field.kind.elementBinaryName:field.kind.binaryName;
            if("java.lang.Float".equals(boxedDomainType(type))) sb.append("case ").append(i).append(": return true;\n");
        }
        sb.append("default:return false;}}\n");
        boolean converters=false,enumParameters=false;
        for(PersistedField field:ec.fields) {
            if(field.converter!=null) converters=true;
            if(field.kind.kind==PropertyTypeKind.Kind.ENUM) enumParameters=true;
        }
        if(converters || enumParameters) {
            sb.append("public Object parameter(int index,Object value) { switch(index) {\n");
            for(int i=0;i<ec.fields.size();i++) {
                PersistedField field=ec.fields.get(i);
                if(field.converter!=null) sb.append("case ").append(i).append(": if(value!=null && !")
                    .append(boxedDomainType(field.domainType)).append(".class.isInstance(value)) throw new IllegalArgumentException(\"Converter input requires ")
                    .append(escape(field.domainType)).append("\"); return ").append(pkg).append("Values.storage(new ").append(field.converter)
                    .append("().toDatabase((").append(field.domainType).append(")value));\n");
                else if(field.kind.kind==PropertyTypeKind.Kind.ENUM) sb.append("case ").append(i)
                    .append(": if(value instanceof String) value=").append(field.kind.binaryName).append(".valueOf((String)value); if(value!=null && !")
                    .append(field.kind.binaryName).append(".class.isInstance(value)) throw new IllegalArgumentException(\"Enum input requires ")
                    .append(escape(field.kind.binaryName)).append(" or a valid constant name\"); return ").append(pkg).append("Values.storage(value);\n");
            }
            sb.append("default:return super.parameter(index,value);}}\n");
        }
        if(ec.embeddedId!=null) {
            String type=ec.embedded.get(ec.embeddedId);
            sb.append("public Object[] keyValues(Object key) { if(key instanceof ").append(type)
                .append(") { ").append(type).append(" value=(").append(type).append(")key; return super.keyValues(new Object[]{");
            for(int i=0;i<ec.idFields.size();i++) {
                if(i>0) sb.append(',');
                String component=ec.idFields.get(i).fieldName.substring(ec.embeddedId.length()+1);
                int parent=component.lastIndexOf('.');
                if(parent>=0) sb.append(embeddedNullCondition(component.substring(0,parent),"value",ec.record)).append(" ? null : ");
                sb.append("value.").append(accessPath(component,ec.record));
            }
            sb.append("}); } return super.keyValues(key); }\n");
        }
        if(ec.syncName!=null) {
            sb.append("public String syncName() { return \"").append(escape(ec.syncName)).append("\"; }\n");
            if(ec.syncClientWins) sb.append("public boolean syncClientWins() { return true; }\n");
            StringBuilder files=new StringBuilder();
            for(int i=0;i<ec.fields.size();i++) if(ec.fields.get(i).syncFile) files.append(" case ").append(i).append(':');
            if(files.length()>0) sb.append("public boolean syncFile(int index) { switch(index) {").append(files).append(" return true; default: return false; } }\n");
            if(!ec.syncCounters.isEmpty()) {
                sb.append("public boolean syncCounter(int index) { switch(index) {");
                for(int i=0;i<ec.fields.size();i++) if(ec.syncCounters.contains(ec.fields.get(i).fieldName)) sb.append(" case ").append(i).append(':');
                sb.append(" return true; default: return false; } }\n");
            }
        }
        if(ec.searchIndex!=null) {
            sb.append("public String searchIndex() { return \"").append(escape(ec.searchIndex)).append("\"; }\n");
            boolean marked=false;
            for(PersistedField field:ec.fields) marked|=field.searchField;
            if(marked) {
                sb.append("public boolean searchField(int index) { switch(index) {");
                for(int i=0;i<ec.fields.size();i++) {
                    PersistedField field=ec.fields.get(i);
                    if(field.searchField||field.isId) sb.append(" case ").append(i).append(':');
                }
                sb.append(" return true; default: return false; } }\n");
            }
        }
        for(int i=0;i<ec.fields.size();i++) {
            if(ec.fields.get(i).sortKey) sb.append("public int sortKeyIndex() { return ").append(i).append("; }\n");
            if(ec.fields.get(i).tenant) sb.append("public int tenantIndex() { return ").append(i).append("; }\n");
        }
        if(ec.generation!=0) sb.append("public int generation() { return ").append(ec.generation)
          .append("; }\npublic String generator() { return ").append('"').append(escape(ec.generator)).append("\"; }\n");
        if(ec.hierarchyRoot!=null) {
            sb.append("public Class hierarchyRoot() { return ").append(ec.hierarchyRoot).append(".class; }\n")
                .append("public int discriminatorIndex() { return ").append(ec.fields.size()-1).append("; }\n")
                .append("public String discriminatorValue() { return \"").append(escape(ec.discriminatorValue)).append("\"; }\n")
                .append("public String[] discriminatorValues() { return new String[]{");
            for(String value:ec.discriminators) sb.append('"').append(escape(value)).append("\",");
            sb.append("}; }\npublic boolean hasRelationship(").append(ec.binaryName).append(" e,int index) { switch(index) {");
            for(RelationField relation:ec.relations) sb.append("case ").append(relation.index).append(": return (Object)e instanceof ").append(relation.declaringType).append(';');
            sb.append("default:return false;} }\n");
            sb.append("public boolean required(").append(ec.binaryName).append(" e,int index) { switch(index) {");
            for(int i=0;i<ec.fields.size();i++) {
                PersistedField field=ec.fields.get(i);
                if(field.declaredRequired) sb.append("case ").append(i).append(": return (Object)e instanceof ").append(field.declaringType).append(';');
            }
            sb.append("default:return false;} }\n");
        }
        sb.append("public boolean required(int index) { switch(index) {");
        for(int i=0;i<ec.fields.size();i++) if(ec.fields.get(i).declaredRequired) sb.append("case ").append(i).append(": return true;");
        sb.append("default:return false;} }\n");
        if(ec.hierarchyRoot!=null) {
            sb.append("public boolean queryAttribute(int index) { switch(index) {");
            for(int i=0;i<ec.fields.size();i++) if(ec.queryFields.contains(ec.fields.get(i).fieldName)) sb.append("case ").append(i).append(": return true;");
            sb.append("default:return false;} }\n");
            sb.append("public boolean queryRelationship(int index) { switch(index) {");
            for(RelationField relation:ec.relations) if(ec.queryRelations.contains(relation.field)) sb.append("case ").append(relation.index).append(": return true;");
            sb.append("default:return false;} }\n");
        }
        sb.append("public boolean primitive(int index) { switch(index) {");
        for(int i=0;i<ec.fields.size();i++) if(ec.fields.get(i).primitive) sb.append("case ").append(i).append(": return true;");
        sb.append("default:return false;} }\n");
        sb.append("public boolean nonNullQueryValue(int index) { switch(index) {\n");
        for(int i=0;i<ec.fields.size();i++) {
            PersistedField field=ec.fields.get(i);
            if(field.primitive && field.converter==null) {
                sb.append("case ").append(i).append(": return ");
                if(field.embeddedParent!=null && field.embeddedParent.length()>0) sb.append("false");
                else if(ec.hierarchyRoot!=null) sb.append(field.declaringType).append(".class.isAssignableFrom(").append(ec.binaryName).append(".class)");
                else sb.append("true");
                sb.append(";\n");
            }
        }
        sb.append("default:return super.nonNullQueryValue(index);}}\n");
        sb.append("public boolean counter(int index) { switch(index) {");
        for(int i=0;i<ec.fields.size();i++) {
            PersistedField field=ec.fields.get(i);
            if(countable(field))
                sb.append("case ").append(i).append(": return true;");
        }
        sb.append("default:return false;} }\n");
        sb.append("  public void lifecycle(").append(ec.binaryName).append(" e,int event) { switch(event) {\n");
        for (int event=0;event<ec.callbacks.length;event++) if(ec.callbacks[event]!=null)
            sb.append("case ").append(event).append(": ").append(ec.callbacks[event]).append("; return;\n");
        sb.append("default: return; }}\n}\n");
        return sb.toString();
    }

    private static String generateDaoSource(EntityClass ec) {
        StringBuilder sb = new StringBuilder(4096);
        if (ec.packageName.length() > 0) {
            sb.append("package ").append(ec.packageName).append(";\n\n");
        }
        sb.append("// Auto-generated by cn1:process-annotations. Do not edit.\n");
        sb.append("@SuppressWarnings({\"all\"})\n");
        sb.append("public final class ").append(ec.daoSimpleName)
                .append(" implements com.codename1.orm.Dao<").append(ec.binaryName).append("> {\n\n");

        // Public static register() hook -- the bootstrap class calls
        // this once per generated dao at app start; the call triggers
        // this class's <clinit> and installs the dao in EntityManager.
        sb.append("    public static void register() {\n");
        sb.append("        com.codename1.impl.orm.Models.register(new ").append(ec.simpleName)
          .append(ec.daoSimpleName.endsWith(BACKEND_DAO_SUFFIX) ? "Cn1BackendModel" : "Cn1Model").append("());\n");
        sb.append(observeRows(ec, ec.daoSimpleName.endsWith(BACKEND_DAO_SUFFIX)));
        sb.append("        com.codename1.impl.orm.DaoRegistry.registerFactory(").append(ec.binaryName)
          .append(".class, new com.codename1.impl.orm.DaoFactory<").append(ec.binaryName).append(">() {\n")
          .append("            public com.codename1.orm.Dao<").append(ec.binaryName).append("> create() { return new ")
          .append(ec.daoSimpleName).append("(); }\n        });\n");
        sb.append("    }\n\n");

        sb.append("    public ").append(ec.daoSimpleName).append("() {\n");
        sb.append("    }\n\n");

        sb.append("    private com.codename1.db.Database db;\n\n");

        sb.append("    public Class<").append(ec.binaryName).append("> type() {\n");
        sb.append("        return ").append(ec.binaryName).append(".class;\n");
        sb.append("    }\n\n");

        sb.append("    public String tableName() {\n");
        sb.append("        return \"").append(escape(ec.tableName)).append("\";\n");
        sb.append("    }\n\n");

        sb.append("    public void attach(com.codename1.db.Database db) {\n");
        sb.append("        this.db = db;\n");
        sb.append("    }\n\n");

        // createTable
        sb.append("    public void createTable() throws java.io.IOException {\n");
        sb.append("        db.execute(\"CREATE TABLE IF NOT EXISTS ").append(escape(ec.tableName)).append(" (")
                .append(buildCreateColumnsSql(ec)).append(")\");\n");
        sb.append("    }\n\n");

        sb.append("    public void dropTable() throws java.io.IOException {\n");
        sb.append("        db.execute(\"DROP TABLE IF EXISTS ").append(escape(ec.tableName)).append("\");\n");
        sb.append("    }\n\n");

        // insert, and save over it
        sb.append("    public void insert(").append(ec.binaryName).append(" e) throws java.io.IOException {\n");
        sb.append("        insertAndGet(e);\n");
        sb.append("    }\n\n");
        sb.append("    public ").append(ec.binaryName).append(" save(").append(ec.binaryName).append(" e) throws java.io.IOException {\n");
        sb.append("        Object _key = ");
        emitFieldRead(sb, ec.idField, "e");
        sb.append(";\n");
        if (ec.idField.autoIncrement) {
            sb.append("        if (_key == null || _key instanceof Number && ((Number) _key).longValue() == 0) return insertAndGet(e);\n");
        }
        sb.append("        if (findById(_key) == null) return insertAndGet(e);\n");
        sb.append("        update(e);\n");
        sb.append("        return e;\n");
        sb.append("    }\n\n");
        sb.append("    private ").append(ec.binaryName).append(" insertAndGet(").append(ec.binaryName).append(" e) throws java.io.IOException {\n");
        List<PersistedField> insertCols = new ArrayList<PersistedField>();
        for (PersistedField f : ec.fields) {
            // Skip auto-increment id column so SQLite assigns the key.
            if (f.isId && f.autoIncrement) continue;
            insertCols.add(f);
        }
        StringBuilder cols = new StringBuilder();
        StringBuilder qmarks = new StringBuilder();
        for (int i = 0; i < insertCols.size(); i++) {
            if (i > 0) { cols.append(", "); qmarks.append(", "); }
            cols.append(insertCols.get(i).columnName);
            qmarks.append("?");
        }
        sb.append("        Object[] _p = new Object[").append(insertCols.size()).append("];\n");
        for (int i = 0; i < insertCols.size(); i++) {
            sb.append("        _p[").append(i).append("] = ");
            emitFieldRead(sb, insertCols.get(i), "e");
            sb.append(";\n");
        }
        sb.append("        db.execute(\"INSERT INTO ").append(escape(ec.tableName))
                .append(" (").append(escape(cols.toString())).append(") VALUES (")
                .append(qmarks).append(")\", _p);\n");
        // Auto-id back-fill.
        if (ec.idField.autoIncrement) {
            sb.append("        com.codename1.db.Cursor _c = db.executeQuery(\"SELECT last_insert_rowid()\");\n");
            sb.append("        try {\n");
            sb.append("            if (_c.next()) {\n");
            sb.append("                long _id = _c.getRow().getLong(0);\n");
            if (ec.record) {
                sb.append("                Fields _s = Fields.of(e);\n");
                emitIdAssign(sb, ec.idField, "_s", "_id");
                sb.append("                return _s.build();\n");
            } else {
                emitIdAssign(sb, ec.idField, "e", "_id");
            }
            sb.append("            }\n");
            sb.append("        } finally { _c.close(); }\n");
        }
        sb.append("        return e;\n");
        sb.append("    }\n\n");

        // update
        sb.append("    public void update(").append(ec.binaryName).append(" e) throws java.io.IOException {\n");
        List<PersistedField> updateCols = new ArrayList<PersistedField>();
        for (PersistedField f : ec.fields) {
            if (f.isId) continue;
            updateCols.add(f);
        }
        StringBuilder setSql = new StringBuilder();
        for (int i = 0; i < updateCols.size(); i++) {
            if (i > 0) setSql.append(", ");
            setSql.append(updateCols.get(i).columnName).append(" = ?");
        }
        sb.append("        Object[] _p = new Object[").append(updateCols.size() + 1).append("];\n");
        for (int i = 0; i < updateCols.size(); i++) {
            sb.append("        _p[").append(i).append("] = ");
            emitFieldRead(sb, updateCols.get(i), "e");
            sb.append(";\n");
        }
        sb.append("        _p[").append(updateCols.size()).append("] = ");
        emitFieldRead(sb, ec.idField, "e");
        sb.append(";\n");
        sb.append("        db.execute(\"UPDATE ").append(escape(ec.tableName)).append(" SET ")
                .append(escape(setSql.toString())).append(" WHERE ").append(ec.idField.columnName)
                .append(" = ?\", _p);\n");
        sb.append("    }\n\n");

        // delete
        sb.append("    public void delete(").append(ec.binaryName).append(" e) throws java.io.IOException {\n");
        sb.append("        db.execute(\"DELETE FROM ").append(escape(ec.tableName)).append(" WHERE ")
                .append(ec.idField.columnName).append(" = ?\", new Object[]{ ");
        emitFieldRead(sb, ec.idField, "e");
        sb.append(" });\n");
        sb.append("    }\n\n");

        // findById
        sb.append("    public ").append(ec.binaryName).append(" findById(Object id) throws java.io.IOException {\n");
        sb.append("        com.codename1.db.Cursor _c = db.executeQuery(\"SELECT * FROM ")
                .append(escape(ec.tableName)).append(" WHERE ").append(ec.idField.columnName)
                .append(" = ?\", new Object[]{ id });\n");
        sb.append("        try {\n");
        sb.append("            if (_c.next()) return readRow(_c);\n");
        sb.append("            return null;\n");
        sb.append("        } finally { _c.close(); }\n");
        sb.append("    }\n\n");

        // findAll
        sb.append("    public java.util.List<").append(ec.binaryName).append("> findAll() throws java.io.IOException {\n");
        sb.append("        com.codename1.db.Cursor _c = db.executeQuery(\"SELECT * FROM ")
                .append(escape(ec.tableName)).append("\");\n");
        sb.append("        java.util.ArrayList<").append(ec.binaryName).append("> _out = new java.util.ArrayList<").append(ec.binaryName).append(">();\n");
        sb.append("        try {\n");
        sb.append("            while (_c.next()) _out.add(readRow(_c));\n");
        sb.append("        } finally { _c.close(); }\n");
        sb.append("        return _out;\n");
        sb.append("    }\n\n");

        // find(where, params)
        sb.append("    public java.util.List<").append(ec.binaryName).append("> find(String where, Object... params) throws java.io.IOException {\n");
        sb.append("        String _sql = \"SELECT * FROM ").append(escape(ec.tableName)).append("\";\n");
        sb.append("        if (where != null && where.length() > 0) _sql = _sql + \" WHERE \" + where;\n");
        sb.append("        com.codename1.db.Cursor _c = db.executeQuery(_sql, params);\n");
        sb.append("        java.util.ArrayList<").append(ec.binaryName).append("> _out = new java.util.ArrayList<").append(ec.binaryName).append(">();\n");
        sb.append("        try {\n");
        sb.append("            while (_c.next()) _out.add(readRow(_c));\n");
        sb.append("        } finally { _c.close(); }\n");
        sb.append("        return _out;\n");
        sb.append("    }\n\n");

        // readRow helper
        sb.append("    private ").append(ec.binaryName).append(" readRow(com.codename1.db.Cursor _c) throws java.io.IOException {\n");
        if (ec.record) {
            sb.append("        Fields e = new Fields();\n");
        } else {
            sb.append("        ").append(ec.binaryName).append(" e = new ").append(ec.binaryName).append("();\n");
        }
        sb.append("        com.codename1.db.Row _r = _c.getRow();\n");
        for (PersistedField f : ec.fields) {
            sb.append("        try {\n");
            sb.append("            int _idx = _c.getColumnIndex(\"").append(escape(f.columnName)).append("\");\n");
            sb.append("            if (_idx >= 0").append(embeddedLeaf(f).length() > 0 ? " && _r.getString(_idx) != null" : "").append(") {\n");
            emitFieldWrite(sb, f, "e", "_r", "_idx");
            sb.append("            }\n");
            sb.append("        } catch (java.io.IOException _ex) { /* column missing -- skip */ }\n");
        }
        sb.append(ec.record ? "        return e.build();\n" : "        return e;\n");
        sb.append("    }\n");
        if (ec.record) emitRecordFields(sb, ec);

        sb.append("}\n");
        return sb.toString();
    }

    /// Reads the compile classpath for `@Entity` classes and processes them as
    /// though they were this module's own.
    ///
    /// For the server and for the app alike: the entities both have a table for
    /// live in the module they share, so neither finds them in its own classes.
    /// Only the JDK's packages are skipped, see [#skipPackage(String)].
    ///
    /// The dao is generated into THIS module either way. The jar it was read
    /// from is somebody else's build output and is not written to.
    private void scanClasspathEntities(ProcessorContext ctx) throws ProcessingException {
        // THIS MODULE'S OWN OUTPUT IS NOT A DEPENDENCY, and it is on this list:
        // Maven's getCompileClasspathElements puts target/classes first. Scanned
        // here it re-enters processClass with fromThisModule false, which is what
        // turns off the backing-source check -- so a class whose .java was
        // deleted or renamed, deliberately skipped moments earlier as an orphan,
        // is accepted on the second pass as somebody else's entity. The stale dao
        // and bootstrap come back, and a removed table can be recreated, until a
        // mvn clean removes the class file. The module's own classes have already
        // been offered to processClass with the check in place; there is nothing
        // here to find a second time.
        File ownOutput = canonical(ctx.getOutputClassDir());
        for (String element : ctx.getCompileClasspath()) {
            File file = new File(element);
            if (file.isDirectory()) {
                if (ownOutput != null && ownOutput.equals(canonical(file))) {
                    continue;
                }
                scanDirectoryForEntities(file, file, ctx);
            } else if (file.isFile()) {
                scanArchiveForEntities(file, ctx);
            }
        }
    }

    /// Canonical form for comparing two paths, or null when it cannot be taken.
    ///
    /// Compared canonically because the two spellings come from different places
    /// -- the mojo's configured output directory and Maven's classpath list --
    /// and need not match character for character for the same directory.
    private static File canonical(File file) {
        if (file == null) {
            return null;
        }
        try {
            return file.getCanonicalFile();
        } catch (IOException unreadable) {
            return file.getAbsoluteFile();
        }
    }

    private void scanDirectoryForEntities(File root, File dir, ProcessorContext ctx)
            throws ProcessingException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                scanDirectoryForEntities(root, child, ctx);
                continue;
            }
            // THE ENTRY NAME, not the file name. This passed child.getName(),
            // which is "Note.class" and never contains a '/', so not one of
            // skipPackage's prefixes could match and the whole rule was dead on
            // this side -- the same dependency was scanned differently depending
            // on whether Maven resolved it as a directory or as a jar. That is
            // the exact shape of the org/ bug recorded on skipPackage, which was
            // fixed there and left here.
            String entryName = root.toPath().relativize(child.toPath()).toString()
                    .replace(File.separatorChar, '/');
            if (!child.getName().endsWith(".class") || skipPackage(entryName)) {
                continue;
            }
            AnnotatedClass cls;
            try {
                cls = ClassScanner.readClass(child);
            } catch (ProcessingException unreadable) {
                // A class file this cannot parse is not an entity. Said out loud
                // rather than swallowed, because the OTHER reading -- that an
                // entity was skipped -- would be invisible.
                ctx.getLog().debug("cn1: skipping unreadable class " + child + ": "
                        + unreadable.getMessage());
                continue;
            }
            // OUTSIDE the catch: an error while ACCEPTING an entity is the
            // build's business, and catching it here would drop an entity with a
            // message nobody sees.
            consider(cls, ctx);
        }
    }

    private void scanArchiveForEntities(File archive, ProcessorContext ctx)
            throws ProcessingException {
        ZipFile zip;
        try {
            zip = new ZipFile(archive);
        } catch (IOException notAnArchive) {
            // A classpath entry that is not a readable archive -- a missing jar,
            // a resources directory named like one. Not an error here: javac
            // already has an opinion about it.
            ctx.getLog().debug("cn1: not a readable archive, not scanned for entities: "
                    + archive);
            return;
        }
        try {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                // Backend bytecode targets Java 8, so only the base entries of a
                // multi-release JAR are visible to the generated daos.
                if (!name.endsWith(".class") || name.startsWith("META-INF/versions/")
                        || skipPackage(name)) {
                    continue;
                }
                AnnotatedClass cls = readEntry(zip, entry, archive, ctx);
                if (cls != null) {
                    // Outside the read, for the reason the directory scan gives.
                    consider(cls, ctx);
                }
            }
        } finally {
            try {
                zip.close();
            } catch (IOException err) {
                ctx.getLog().debug("cn1: could not close " + archive + ": " + err.getMessage());
            }
        }
    }

    /// One class out of an archive, or null when it cannot be read.
    private static AnnotatedClass readEntry(ZipFile zip, ZipEntry entry, File archive,
                                            ProcessorContext ctx) {
        InputStream in = null;
        try {
            in = zip.getInputStream(entry);
            return ClassScanner.readClass(in, archive);
        } catch (IOException unreadable) {
            ctx.getLog().debug("cn1: skipping unreadable entry " + entry.getName() + " in "
                    + archive + ": " + unreadable.getMessage());
            return null;
        } catch (ProcessingException unreadable) {
            ctx.getLog().debug("cn1: skipping unparseable entry " + entry.getName() + " in "
                    + archive + ": " + unreadable.getMessage());
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException err) {
                    ctx.getLog().debug("cn1: could not close " + entry.getName() + ": "
                            + err.getMessage());
                }
            }
        }
    }

    /// Packages no application entity can be in, skipped so a scan does not read
    /// every class of the runtime to learn it has no annotations.
    ///
    /// Deliberately SHORT. An earlier version skipped `org/` and `kotlin/` as
    /// well, which reads as "libraries" and is not: `org.example` is one of the
    /// most ordinary package names an application has, and an entity there,
    /// shipped in a jar, was silently never given a dao -- while the same class
    /// worked when Maven resolved the dependency as a directory, because only
    /// the archive scan consulted this. A few thousand extra class headers cost
    /// milliseconds; a skipped entity costs a server that fails on its first
    /// query.
    ///
    /// What is left cannot hold an application's entity at all: the JDK's own
    /// namespaces, which no application may add a class to.
    ///
    /// `com/codename1/backend/` and `com/codename1/annotations/` USED to be here
    /// as well, on the reasoning that they are the runtime's own. That is the
    /// same reasoning `org/` was removed for: a package belonging to a library
    /// is not a package an application cannot put a class in, and a shared
    /// entity squatting one of them was dropped from a jar while the identical
    /// class was accepted from a reactor directory. The annotation is what
    /// decides whether a class is an entity, so let it decide -- the runtime
    /// declares no `@Entity` of its own for this to pick up, and reading a few
    /// hundred more class headers costs milliseconds against a server that fails
    /// on its first query.
    private static boolean skipPackage(String entryName) {
        return entryName.startsWith("java/") || entryName.startsWith("javax/");
    }

    /// Runs one class found on the classpath through the same acceptance the
    /// module's own classes get. Classes without `@Entity` fall out inside.
    private void consider(AnnotatedClass cls, ProcessorContext ctx) throws ProcessingException {
        if (cls == null || accepted.containsKey(cls.getBinaryName())) {
            return;
        }
        if (cls.getClassAnnotation(RepositoryGenerator.REPOSITORY) != null) {
            // Regenerate dependency repositories in this module, like its entity DAOs.
            // The fixed-name application bootstrap shadows dependency bootstraps.
            boolean found = false;
            for (AnnotatedClass repository : repositories) {
                if (repository.getBinaryName().equals(cls.getBinaryName())) {
                    found = true;
                    break;
                }
            }
            if (!found && ctx.lookup(cls.getInternalName()) == null) {
                repositories.add(cls);
            }
        }
        processClass(cls, ctx, false);
    }

    /// The kind constants on `com.codename1.db.sql.Dialect`, mirrored here
    /// because the plugin cannot depend on the backend runtime: it GENERATES
    /// against it. The generated source names the constants rather than these
    /// numbers, so a change on that side is a compile error in the generated
    /// code rather than a silently wrong column type -- these are only what the
    /// processor's own validation compares.
    static final int KIND_TEXT = 0;
    static final int KIND_INTEGER = 1;
    static final int KIND_BIGINT = 2;
    static final int KIND_REAL = 3;
    static final int KIND_BLOB = 4;
    static final int KIND_BOOLEAN = 5;
    static final int KIND_TIMESTAMP = 6;

    private static final String ORM = "com.codename1.backend.orm.";
    /// The column-to-field conversions. They are the core's, compiled into the
    /// backend as a shared class (`@SharedWithBackend`), so the client and the
    /// server daos convert through one implementation.
    private static final String SHARED_VALUES = "com.codename1.impl.orm.Values.";

    /// The portable column kind for a field's Java type.
    ///
    /// Note what is NOT here: a date is a `TIMESTAMP` kind, which every engine
    /// stores as epoch milliseconds in an integer column rather than as its own
    /// timestamp type. A native timestamp comes back as text in the server's own
    /// DateStyle and time zone, so the column that looked more correct is the one
    /// that does not round-trip the same way on three engines.
    private static int dialectKind(PropertyTypeKind k) {
        switch (k.kind) {
            case INT: case SHORT: case BYTE:
                return KIND_INTEGER;
            case LONG:
                return KIND_BIGINT;
            case DOUBLE: case FLOAT:
                return KIND_REAL;
            case BOOLEAN:
                return KIND_BOOLEAN;
            case DATE:
                return KIND_TIMESTAMP;
            case BYTE_ARRAY:
                return KIND_BLOB;
            case CHAR:
                // The CODE UNIT, not one-character text. A char field that was
                // never assigned holds '\0', and PostgreSQL refuses a NUL inside
                // a text value -- so a text column made an untouched char field
                // impossible to insert there while it worked on SQLite. See
                // Values.asCodeUnit. The client dao keeps its own TEXT mapping:
                // it talks to a SQLite file, which has neither problem, and its
                // schema is already written.
                return KIND_INTEGER;
            case STRING:
            default:
                return KIND_TEXT;
        }
    }

    /// Whether a DATABASE can generate a key this field can hold.
    ///
    /// Integers, and wide enough ones: `byte` and `short` are integers and were
    /// accepted by an earlier version of this check, but a generated key leaves
    /// their range after 127 and 32,767 rows. The generated setter then NARROWS
    /// what came back -- silently, and to a negative number -- so the entity
    /// carries a key no row has and every later update and delete either misses
    /// or hits a row that belongs to something else. A table reaching 128 rows
    /// is not an edge case.
    private static boolean isGeneratableKey(PropertyTypeKind kind) {
        return kind.kind == PropertyTypeKind.Kind.INT || kind.kind == PropertyTypeKind.Kind.LONG
                || kind.kind == PropertyTypeKind.Kind.PROPERTY
                        && ("java.lang.Integer".equals(kind.elementBinaryName) || "java.lang.Long".equals(kind.elementBinaryName));
    }

    /// The source spelling of a kind, so the generated class references the
    /// constant instead of the number behind it.
    private static String kindConstant(int kind) {
        switch (kind) {
            case KIND_INTEGER: return "com.codename1.db.sql.Dialect.INTEGER";
            case KIND_BIGINT: return "com.codename1.db.sql.Dialect.BIGINT";
            case KIND_REAL: return "com.codename1.db.sql.Dialect.REAL";
            case KIND_BLOB: return "com.codename1.db.sql.Dialect.BLOB";
            case KIND_BOOLEAN: return "com.codename1.db.sql.Dialect.BOOLEAN";
            case KIND_TIMESTAMP: return "com.codename1.db.sql.Dialect.TIMESTAMP";
            default: return "com.codename1.db.sql.Dialect.TEXT";
        }
    }

    /// Whether a field can hold null, which is what separates `int` from
    /// `Integer` and decides both halves of the generated access.
    /// The longest identifier every engine stores whole.
    ///
    /// SQLite has no limit worth naming, MySQL refuses one over 64 characters,
    /// and PostgreSQL TRUNCATES past 63 bytes rather than refusing -- which is
    /// the worse of the two, because two long names that differ only past the
    /// cut become one table and nothing says so. Measured: a 70-character table
    /// name is accepted by SQLite, accepted-and-truncated by PostgreSQL, and
    /// refused by MySQL with "Identifier name ... is too long".
    ///
    /// So the tightest limit is the limit, checked in BYTES because
    /// PostgreSQL's is a byte count and a non-ASCII name spends more than one
    /// per character.
    static final int MAX_IDENTIFIER_BYTES = 63;

    private static boolean tooLongForAnEngine(String identifier) {
        return identifier != null && utf8Length(identifier) > MAX_IDENTIFIER_BYTES;
    }

    /// UTF-8 length without encoding the string, so no charset has to be named.
    private static int utf8Length(String identifier) {
        int total = 0;
        for (int iter = 0; iter < identifier.length(); iter++) {
            char c = identifier.charAt(iter);
            if (c < 0x80) {
                total += 1;
            } else if (c < 0x800) {
                total += 2;
            } else if (c >= 0xd800 && c <= 0xdbff) {
                // A surrogate PAIR is one code point in four bytes, counted at
                // the high half so the low half adds nothing.
                total += 4;
            } else if (c >= 0xdc00 && c <= 0xdfff) {
                total += 0;
            } else {
                total += 3;
            }
        }
        return total;
    }

    /// Whether the field is a Java PRIMITIVE, which is the set that cannot hold
    /// null and therefore the set whose columns are declared NOT NULL.
    ///
    /// Not `!isBoxed`: that asks whether the binary name contains a dot, which
    /// `byte[]` does not -- so a blob column was declared NOT NULL and every
    /// entity with an unset one failed to insert. The kind is what carries the
    /// answer, and it has to be paired with `boxed` because Integer and int
    /// share a kind.
    private static boolean isJavaPrimitive(PersistedField f) {
        if (f.boxed) {
            return false;
        }
        switch (f.kind.kind) {
            case INT: case LONG: case SHORT: case BYTE:
            case CHAR: case DOUBLE: case FLOAT: case BOOLEAN:
                return true;
            default:
                return false;
        }
    }

    private static boolean isBoxed(PropertyTypeKind k) {
        String binary = k.binaryName;
        if (binary == null) {
            return false;
        }
        return binary.indexOf('.') >= 0;
    }

    /// The server-side dao: an `EntityDefinition` describing the table and
    /// reading and writing the entity's fields by index.
    ///
    /// There is no SQL in here, which is the difference that matters. The
    /// statements are built by the runtime from this description and the
    /// connection's dialect, so ONE generated class serves SQLite, PostgreSQL
    /// and MySQL -- and the development loop against a file and the production
    /// deployment against a server run the same generated code.
    private static String generateBackendDaoSource(EntityClass ec) {
        StringBuilder sb = new StringBuilder(4096);
        if (ec.packageName.length() > 0) {
            sb.append("package ").append(ec.packageName).append(";\n\n");
        }
        sb.append("// Auto-generated by cn1:process-annotations. Do not edit.\n");
        sb.append("@SuppressWarnings({\"all\"})\n");
        sb.append("@com.codename1.backend.annotations.Generated\n");
        sb.append("public final class ").append(ec.daoSimpleName)
          .append(" extends ").append(ORM).append("EntityDefinition {\n\n");

        sb.append("    private static final ").append(ORM).append("ColumnDefinition[] COLUMNS = {\n");
        for (int i = 0; i < ec.fields.size(); i++) {
            PersistedField f = ec.fields.get(i);
            sb.append("        new ").append(ORM).append("ColumnDefinition(\"")
              .append(escape(f.fieldName)).append("\", \"").append(escape(f.columnName))
              .append("\", ").append(kindConstant(f.dialectKind)).append(", ")
              .append(f.nullable).append(", ");
            if (f.explicitSqlType == null) {
                sb.append("null");
            } else {
                sb.append('"').append(escape(f.explicitSqlType)).append('"');
            }
            sb.append(", ").append(f.isId).append(", ")
              .append(f.isId && f.autoIncrement).append(")")
              .append(i + 1 < ec.fields.size() ? ",\n" : "\n");
        }
        sb.append("    };\n\n");

        // The hook the generated bootstrap calls. Same name and same shape as
        // the client flavour's, so one bootstrap source serves both.
        sb.append("    public static void register() {\n");
        sb.append("        com.codename1.impl.orm.Models.register(new ").append(ec.simpleName)
          .append(ec.daoSimpleName.endsWith(BACKEND_DAO_SUFFIX) ? "Cn1BackendModel" : "Cn1Model").append("());\n");
        sb.append("        ").append(ORM).append("EntityManager.register(new ")
          .append(ec.daoSimpleName).append("());\n");
        sb.append("    }\n\n");

        sb.append("    public ").append(ec.daoSimpleName).append("() {\n    }\n\n");

        sb.append("    public Class type() {\n");
        sb.append("        return ").append(ec.binaryName).append(".class;\n");
        sb.append("    }\n\n");

        sb.append("    public String table() {\n");
        sb.append("        return \"").append(escape(ec.tableName)).append("\";\n");
        sb.append("    }\n\n");

        sb.append("    public ").append(ORM).append("ColumnDefinition[] columns() {\n");
        sb.append("        return COLUMNS;\n");
        sb.append("    }\n\n");

        sb.append("    public Object newInstance() {\n");
        if (ec.record) {
            sb.append("        throw new UnsupportedOperationException(\"A record is built with construct\");\n");
        } else {
            sb.append("        return new ").append(ec.binaryName).append("();\n");
        }
        sb.append("    }\n\n");

        sb.append("    public Object get(Object entity, int index) {\n");
        sb.append("        ").append(ec.binaryName).append(" e = (").append(ec.binaryName)
          .append(")entity;\n");
        sb.append("        switch(index) {\n");
        for (int i = 0; i < ec.fields.size(); i++) {
            sb.append("            case ").append(i).append(": return ");
            emitBackendRead(sb, ec.fields.get(i));
            sb.append(";\n");
        }
        sb.append("        }\n");
        sb.append("        return null;\n");
        sb.append("    }\n\n");

        if (ec.record) {
            sb.append("    public void set(Object entity, int index, Object value) {\n");
            sb.append("        throw new UnsupportedOperationException(\"A record is copied with with()\");\n");
            sb.append("    }\n\n");
            sb.append("    public boolean immutable() {\n        return true;\n    }\n\n");
            sb.append("    public Object with(Object entity, int index, Object value)\n");
            sb.append("            throws java.io.IOException {\n");
            sb.append("        Fields e = Fields.of((").append(ec.binaryName).append(")entity);\n");
            sb.append("        switch(index) {\n");
            for (int i = 0; i < ec.fields.size(); i++) {
                sb.append("            case ").append(i).append(": ");
                emitBackendWrite(sb, ec.fields.get(i));
                sb.append(" break;\n");
            }
            sb.append("            default: throw new IllegalArgumentException(\"Unknown column \" + index);\n");
            sb.append("        }\n");
            sb.append("        return e.build();\n");
            sb.append("    }\n\n");
            sb.append("    public Object construct(Object[] values) throws java.io.IOException {\n");
            sb.append("        Fields e = new Fields();\n        Object value;\n");
            for (int i = 0; i < ec.fields.size(); i++) {
                sb.append("        value = values[").append(i).append("]; ").append(embeddedLeaf(ec.fields.get(i)));
                emitBackendWrite(sb, ec.fields.get(i));
                sb.append('\n');
            }
            sb.append("        return e.build();\n");
            sb.append("    }\n");
            emitRecordFields(sb, ec);
        } else {
        sb.append("    public void set(Object entity, int index, Object value)\n");
        sb.append("            throws java.io.IOException {\n");
        sb.append("        ").append(ec.binaryName).append(" e = (").append(ec.binaryName)
          .append(")entity;\n");
        sb.append("        switch(index) {\n");
        for (int i = 0; i < ec.fields.size(); i++) {
            sb.append("            case ").append(i).append(": ");
            emitBackendWrite(sb, ec.fields.get(i));
            sb.append(" return;\n");
        }
        sb.append("        }\n");
        sb.append("    }\n");
        }

        sb.append("}\n");
        return sb.toString();
    }

    /// A field as a bound parameter: Long, Double, String, byte[] or null,
    /// which is the set `Database` binds and returns on every engine.
    private static void emitBackendRead(StringBuilder sb, PersistedField f) {
        String field = f.relation==null ? ref("e", f) : "e." + f.relation.field;
        sb.append(recordEmbeddedGuard(f, "e"));
        if (f.relation != null && f.record) {
            sb.append("com.codename1.impl.orm.Refs.key(e.").append(f.relation.field).append("(), ").append(f.relationPart).append(")");
            return;
        }
        if (f.relation != null) {
            sb.append("com.codename1.impl.orm.Models.foreignKey(e, ").append(f.relation.index)
              .append(", ").append(field).append(", ").append(f.relationPart).append(")");
            return;
        }
        if(f.converter!=null) {
            sb.append("com.codename1.impl.orm.Values.storage(new ").append(f.converter).append("().toDatabase(").append(field).append("))");return;
        }
        switch (f.kind.kind) {
            case ENUM:
                sb.append(field).append(" == null ? null : ").append(field).append(".name()");
                return;
            case STRING:
            case BYTE_ARRAY:
                sb.append(field);
                return;
            case INT: case LONG: case SHORT: case BYTE:
                if (f.boxed) {
                    sb.append(field).append(" == null ? null : Long.valueOf(")
                      .append(field).append(".longValue())");
                } else {
                    sb.append("Long.valueOf(").append(field).append(")");
                }
                return;
            case DOUBLE: case FLOAT:
                if (f.boxed) {
                    sb.append(field).append(" == null ? null : Double.valueOf(")
                      .append(field).append(".doubleValue())");
                } else {
                    sb.append("Double.valueOf(").append(field).append(")");
                }
                return;
            case BOOLEAN:
                if (f.boxed) {
                    sb.append(field).append(" == null ? null : Long.valueOf(")
                      .append(field).append(".booleanValue() ? 1L : 0L)");
                } else {
                    sb.append("Long.valueOf(").append(field).append(" ? 1L : 0L)");
                }
                return;
            case CHAR:
                if (f.boxed) {
                    sb.append(field).append(" == null ? null : Long.valueOf(")
                      .append(field).append(".charValue())");
                } else {
                    sb.append("Long.valueOf(").append(field).append(")");
                }
                return;
            case DATE:
                sb.append(field).append(" == null ? null : Long.valueOf(")
                  .append(field).append(".getTime())");
                return;
            default:
                // UNREACHABLE by construction: every kind an entity can persist
                // has a case above, and the rest are refused in consider()
                // before they reach here. It throws rather than falling back
                // because the fallback that reads naturally -- bind null, assign
                // nothing -- is silent DATA LOSS: a field kind added to the enum
                // later would be written as NULL and read back as its default,
                // on a build with no error in it. A crash names the field.
                throw new IllegalStateException("no server-side binding for field "
                        + f.fieldName + " of kind " + f.kind.kind);
        }
    }

    /// Deletes the bootstrap left behind when the last `@Entity` goes away.
    ///
    /// Returning early with nothing to generate leaves the bootstrap from the
    /// PREVIOUS run in the output directory, and the generated entry point asks
    /// whether that file exists -- deliberately, because entities can come from
    /// a jar rather than from this module, so the file is the only answer for
    /// them. The stale one then made a server register definitions for entities
    /// that are gone: it reopens the datasource, recreates tables the developer
    /// removed, or fails against fields that no longer exist, and only
    /// `mvn clean` explains it.
    ///
    /// Only OUR output is removed, by the same marker the collision check reads.
    /// A bootstrap written before that marker existed is left alone, which is
    /// the behaviour this replaces and costs one clean.
    ///
    /// The generated DAOS are deliberately left: nothing references one once the
    /// bootstrap that named it is gone, and the translator drops a class nothing
    /// references. It is the bootstrap that gets INVOKED, so it is the one whose
    /// staleness is visible at runtime.
    ///
    /// Backend flavour only. The client bootstrap has the same shape and has
    /// shipped that way; changing it is a decision to make on its own.
    private void removeAStaleBootstrap(ProcessorContext ctx) {
        if (!backend) {
            return;
        }
        AnnotatedClass existing = ctx.lookup(BACKEND_BOOTSTRAP_BINARY.replace('.', '/'));
        if (existing == null || !existing.getClassAnnotations().containsKey(GENERATED_DESC)) {
            return;
        }
        File stale = new File(ctx.getOutputClassDir(),
                BACKEND_BOOTSTRAP_BINARY.replace('.', File.separatorChar) + ".class");
        if (stale.isFile() && stale.delete()) {
            ctx.getLog().info("cn1: removed " + BACKEND_BOOTSTRAP_BINARY
                    + ", which this module no longer has any @Entity for");
        }
    }

    /// Removes the compiled migrations of a previous run from a module that no
    /// longer has any script or Java migration.
    ///
    /// Nothing else would. A module that drops its last script generates no
    /// `cn1app.BackendMigrations`, and the one in the output directory stays --
    /// with `cn1app.BackendMigrationsCli` beside it, which is what the migrate
    /// goals launch. `cn1:migrate` on such a module then applied scripts that
    /// were deleted from it, to whatever database it was pointed at, and only
    /// `mvn clean` explained why.
    ///
    /// A server's classes are removed by the marker every generated source of
    /// a server carries, as the bootstrap is. An application's
    /// `cn1app.ClientMigrations` carries none, so it is removed by its name:
    /// `cn1app` is a package this processor generates into and nothing else
    /// does. An application with no entity left either would keep the bootstrap
    /// that registers the class just removed, so that goes with it -- a
    /// bootstrap this method leaves alone in every other case, as
    /// [#removeAStaleBootstrap] says.
    ///
    /// @param noEntities whether the module has no entity either, so that no
    /// bootstrap is about to be generated over the old one
    /// @param keepEntryPoint whether the goals' entry point is about to be
    /// generated again, for a set the module did not write -- it then stays,
    /// and only the module's own compiled scripts go
    private void removeStaleMigrations(ProcessorContext ctx, boolean noEntities,
            boolean keepEntryPoint) {
        String[] names = !backend ? new String[] {MigrationGenerator.CLIENT_BINARY}
                : keepEntryPoint ? new String[] {MigrationGenerator.BACKEND_BINARY}
                : new String[] {MigrationGenerator.BACKEND_BINARY,
                    MigrationGenerator.BACKEND_CLI_BINARY};
        boolean removed = false;
        for (String name : names) {
            if (backend) {
                AnnotatedClass existing = ctx.lookup(name.replace('.', '/'));
                if (existing == null
                        || !existing.getClassAnnotations().containsKey(GENERATED_DESC)) {
                    continue;
                }
            }
            if (deleteGenerated(ctx, name)) {
                removed = true;
                ctx.getLog().info("cn1: removed " + name
                        + ", which this module no longer has any migration for");
            }
        }
        if (!backend && removed && noEntities && deleteGenerated(ctx, BOOTSTRAP_BINARY)) {
            ctx.getLog().info("cn1: removed " + BOOTSTRAP_BINARY
                    + ", which registered the migrations this module no longer has");
        }
    }

    private void removeStaleRepositories(ProcessorContext ctx) throws ProcessingException {
        Set<String> live = new LinkedHashSet<String>();
        for (AnnotatedClass repository : repositories) live.add(repository.getBinaryName() + "Cn1Repository");
        for (AnnotatedClass cls : ctx.getClassIndex().values()) {
            String name = cls.getBinaryName();
            if (!name.endsWith("Cn1Repository") || live.contains(name)
                    || (cls.getClassAnnotation(GENERATED_DESC) == null
                        && cls.getClassAnnotation(REPOSITORY_GENERATED_DESC) == null)) continue;
            String owner = name.substring(0, name.length() - "Cn1Repository".length()).replace('.', '/');
            if (!cls.getInterfaceInternalNames().contains(owner)) continue;
            if (!deleteGenerated(ctx, name)) {
                throw new ProcessingException("Could not remove stale generated repository " + name + "; run a clean build");
            }
            ctx.getLog().info("cn1: removed " + name + ", whose repository annotation or source was removed");
        }
    }

    /// Deletes a generated class and the classes nested in it from the output
    /// directory; whether the class itself was there and is gone.
    private static boolean deleteGenerated(ProcessorContext ctx, String binaryName) {
        File file = new File(ctx.getOutputClassDir(),
                binaryName.replace('.', File.separatorChar) + ".class");
        if (!file.isFile()) {
            return false;
        }
        final String nested = file.getName().substring(0, file.getName().length() - 6) + "$";
        File[] siblings = file.getParentFile().listFiles();
        if (siblings != null) {
            for (File sibling : siblings) {
                if (sibling.isFile() && sibling.getName().startsWith(nested)
                        && sibling.getName().endsWith(".class") && !sibling.delete()) {
                    ctx.getLog().warn("cn1: could not remove the stale " + sibling);
                }
            }
        }
        if (!file.delete()) {
            ctx.getLog().warn("cn1: could not remove the stale " + file + "; it holds "
                    + "migrations this module no longer has, and the migrate goals would run "
                    + "them. Delete it, or run a clean build.");
            return false;
        }
        return true;
    }

    /// Refuses to generate over a class the project already has.
    ///
    /// What is compiled here lands in the same output directory, so a name that
    /// already exists is simply overwritten -- silently, because what is
    /// generated compiles perfectly well and javac never sees the two as
    /// duplicates: the existing one is a classpath class, not a second source.
    ///
    /// The name being taken is not enough to refuse. An incremental build runs
    /// process-classes again without a clean and finds the dao this processor
    /// wrote on the first pass, so an unconditional lookup reports our own
    /// output as a collision and every second build fails. The generated
    /// sources carry `@Generated` for exactly this reason; a real user-defined
    /// collision has no marker and is still refused. The daos have carried the
    /// marker since they were first generated, so no existing output is read as
    /// a collision by this. The same shape as
    /// RestServerAnnotationProcessor and RestControllerAnnotationProcessor,
    /// which learned it the same way.
    ///
    /// Backend only, deliberately: the client flavour has shipped without this
    /// check and adding it there would turn a working build into a failing one
    /// for anyone who already collided, which is a change to make on its own.
    private boolean wouldReplaceAnExistingClass(String binaryName, String what,
            ProcessorContext ctx) {
        AnnotatedClass existing = ctx.lookup(binaryName.replace('.', '/'));
        if (existing == null) {
            return false;
        }
        if (existing.getClassAnnotations().containsKey(GENERATED_DESC)
                || (what.startsWith("repository for ")
                    && existing.getClassAnnotations().containsKey(REPOSITORY_GENERATED_DESC))) {
            return false;
        }
        ctx.error(binaryName + " already exists, and the " + what + " generated here would "
                + "replace it. Rename that class, or rename the entity the name is "
                + "derived from.");
        return true;
    }

    /// A primitive field's column value, refused when it is SQL NULL.
    ///
    /// The conversions take a fallback and would answer it, so a null column
    /// read into an int gave the field 0 -- indistinguishable from a row that
    /// really holds 0. The tables this ORM creates declare such a column NOT
    /// NULL, so this is what answers for the ones it did not create.
    private static String required(PersistedField f) {
        return SHARED_VALUES + "required(value, \"" + f.fieldName + "\")";
    }

    /// A column value into a field, through the tolerant conversions in
    /// `Values`: the same column is a Long from one engine and exact text from
    /// another, and neither is the field's type.
    private static void emitBackendWrite(StringBuilder sb, PersistedField f) {
        if(f.converter!=null) {
            String conversion=storageConversion(f.kind.binaryName,"value");
            sb.append(target("e", f)).append(" = new ").append(f.converter).append("().fromDatabase(").append(conversion).append(");");return;
        }
        String field = f.relation==null ? target("e", f) : "e." + f.relation.field;
        String values = SHARED_VALUES;
        if (f.relation != null) return;
        switch (f.kind.kind) {
            case ENUM:
                sb.append(field).append(" = value == null ? null : ").append(f.kind.binaryName).append(".valueOf(").append(values).append("asString(value));");
                return;
            case STRING:
                sb.append(field).append(" = ").append(values).append("asString(value);");
                return;
            case INT:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asIntObject(value);" : "asInt(" + required(f) + ", 0);");
                return;
            case LONG:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asLongObject(value);" : "asLong(" + required(f) + ", 0L);");
                return;
            case SHORT:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asShortObject(value);" : "asShort(" + required(f) + ", (short)0);");
                return;
            case BYTE:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asByteObject(value);" : "asByte(" + required(f) + ", (byte)0);");
                return;
            case DOUBLE:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asDoubleObject(value);" : "asDouble(" + required(f) + ", 0);");
                return;
            case FLOAT:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asFloatObject(value);" : "asFloat(" + required(f) + ", 0);");
                return;
            case BOOLEAN:
                sb.append(field).append(" = ").append(values)
                  .append(f.boxed ? "asBooleanObject(value);" : "asBoolean(" + required(f) + ", false);");
                return;
            case CHAR:
                // asCodeUnit, not asString: reading the boxed form through
                // asString kept the first character of whatever a blob happened
                // to decode to, while the primitive char field beside it refused
                // the same row. Both read the integer the column holds.
                if (f.boxed) {
                    sb.append(field).append(" = ").append(values).append("asCodeUnitObject(value);");
                } else {
                    sb.append(field).append(" = ").append(values)
                      .append("asCodeUnit(").append(required(f)).append(", '\\0');");
                }
                return;
            case DATE:
                sb.append(field).append(" = ").append(values).append("asDate(value);");
                return;
            case BYTE_ARRAY:
                sb.append(field).append(" = ").append(values).append("asBytes(value);");
                return;
            default:
                // The other half of the same rule; see emitBackendRead.
                throw new IllegalStateException("no server-side read for field "
                        + f.fieldName + " of kind " + f.kind.kind);
        }
    }

    private static String generateBootstrapSource(Iterable<EntityClass> classes, Iterable<AnnotatedClass> repositories, boolean backend,
            boolean migrations) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append("package ").append(BOOTSTRAP_PACKAGE).append(";\n\n");
        sb.append("// Auto-generated by cn1:process-annotations. Do not edit.\n");
        sb.append("///\n");
        if (backend) {
            sb.append("/// Server-side dao bootstrap. The generated entry point\n");
            sb.append("/// constructs this before it starts listening; a hand-written\n");
            sb.append("/// main writes `new cn1app.BackendDaoBootstrap();` itself.\n");
            sb.append("///\n");
            sb.append("/// It exists because nothing may look a dao up by name: the\n");
            sb.append("/// translator drops a class nothing references, so the direct\n");
            sb.append("/// references below are what keep the generated daos alive.\n");
        } else {
            sb.append("/// SQLite dao bootstrap. The iOS / Android per-build application\n");
            sb.append("/// stub instantiates this class before Display.init (the build\n");
            sb.append("/// server probes the project zip for it and emits the install line\n");
            sb.append("/// conditionally); JavaSEPort.postInit picks it up via\n");
            sb.append("/// Class.forName for the simulator and desktop runs.\n");
        }
        sb.append("@SuppressWarnings({\"all\"})\n");
        String simple = backend ? BACKEND_BOOTSTRAP_SIMPLE : BOOTSTRAP_SIMPLE;
        if (backend) {
            // The collision check reads this: without it the bootstrap written
            // on the first pass looks like an application class on the second.
            sb.append("@com.codename1.backend.annotations.Generated\n");
        }
        sb.append("public final class ").append(simple).append(" {\n");
        sb.append("    public ").append(simple).append("() {\n");
        for (EntityClass ec : classes) {
            sb.append("        ").append(ec.daoBinaryName).append(".register();\n");
        }
        for (AnnotatedClass repository : repositories) {
            sb.append("        ").append(repository.getBinaryName()).append("Cn1Repository.register();\n");
        }
        if (migrations) {
            // By direct reference, like the daos: nothing may look the set up by name.
            sb.append("        ").append(backend ? "com.codename1.backend.Migrations" : "com.codename1.db.Migrations")
                    .append(".register(").append(MigrationGenerator.binaryName(backend)).append(".create());\n");
        }
        sb.append("    }\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String packageOf(String binary) {
        int dot = binary.lastIndexOf('.');
        return dot < 0 ? "" : binary.substring(0, dot);
    }

    private static String buildCreateColumnsSql(EntityClass ec) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ec.fields.size(); i++) {
            PersistedField f = ec.fields.get(i);
            if (i > 0) sb.append(", ");
            sb.append(f.columnName).append(' ');
            if (f.isId) {
                if (f.autoIncrement) {
                    sb.append("INTEGER PRIMARY KEY AUTOINCREMENT");
                } else {
                    sb.append(f.sqlType).append(" PRIMARY KEY");
                }
            } else {
                sb.append(f.sqlType);
                if (!f.nullable) sb.append(" NOT NULL");
            }
        }
        return sb.toString();
    }

    private static String defaultSqlType(PropertyTypeKind k) {
        if (k.kind == PropertyTypeKind.Kind.PROPERTY) {
            return defaultSqlTypeForBinary(k.elementBinaryName);
        }
        switch (k.kind) {
            case INT: case LONG: case SHORT: case BYTE: case BOOLEAN: case DATE:
                return "INTEGER";
            case DOUBLE: case FLOAT:
                return "REAL";
            case BYTE_ARRAY:
                return "BLOB";
            case CHAR: case STRING:
            default:
                return "TEXT";
        }
    }

    private static String defaultSqlTypeForBinary(String binary) {
        if ("java.lang.String".equals(binary)) return "TEXT";
        if ("java.lang.Integer".equals(binary) || "java.lang.Long".equals(binary)
                || "java.lang.Short".equals(binary) || "java.lang.Byte".equals(binary)
                || "java.lang.Boolean".equals(binary) || "java.util.Date".equals(binary)) {
            return "INTEGER";
        }
        if ("java.lang.Double".equals(binary) || "java.lang.Float".equals(binary)) {
            return "REAL";
        }
        return "TEXT";
    }

    /// A record's relationships: each is read out of the holder its component
    /// carries, and put back into it in place. Only an `Optional`, or a
    /// component with no holder, needs a copy of the record, which
    /// `withRelation` answers and the session takes in its place.
    private static void emitRecordRelations(StringBuilder sb, EntityClass ec, String pkg) {
        sb.append("}; }\n  public Object relation(").append(ec.binaryName).append(" e, int index) { switch(index) {\n");
        for (RelationField relation : ec.relations) {
            sb.append("case ").append(relation.index).append(": return ").append(pkg).append("Refs.value(e.")
              .append(relation.field).append("());\n");
        }
        sb.append("default: throw new IllegalArgumentException(); }}\n");
        sb.append("  public Object holder(").append(ec.binaryName).append(" e, int index) { switch(index) {\n");
        for (RelationField relation : ec.relations) {
            sb.append("case ").append(relation.index).append(": return e.").append(relation.field).append("();\n");
        }
        sb.append("default: throw new IllegalArgumentException(); }}\n");
        sb.append("  public ").append(ec.binaryName).append(" withRelation(").append(ec.binaryName)
          .append(" e, int index, Object value) { switch(index) {\n");
        for (RelationField relation : ec.relations) {
            sb.append("case ").append(relation.index).append(": {\n");
            String copy;
            if ("optional".equals(relation.holder)) {
                sb.append("  if (e.").append(relation.field).append("() != null && e.").append(relation.field)
                  .append("().orElse(null) == value) return e;\n");
                copy = "java.util.Optional.ofNullable((" + relation.target + ")value)";
            } else {
                sb.append("  if (").append(pkg).append("Refs.fill(e.").append(relation.field).append("(), value)) return e;\n");
                copy = "ref".equals(relation.holder) ? "com.codename1.orm.Ref.of((" + relation.target + ")value)"
                        : "set".equals(relation.holder) ? pkg + "Refs.set(value)" : pkg + "Refs.list(value)";
            }
            sb.append("  Fields s = Fields.of(e);\n  s.").append(relation.field).append(" = ").append(copy)
              .append(";\n  return s.build();\n}\n");
        }
        sb.append("default: throw new IllegalArgumentException(); }}\n");
        sb.append("  public void relation(").append(ec.binaryName).append(" e, int index, Object value) {\n")
          .append("    if (withRelation(e, index, value) != e) throw new IllegalStateException(\"A record takes this relationship as a copy\");\n  }\n");
    }

    /// How generated code reads `f` from the entity held in `inst`: the field,
    /// or a record's accessor of the same name.
    private static String ref(String inst, PersistedField f) {
        return inst + "." + (f.record ? f.fieldName.replace(".", "().") + "()" : f.fieldName);
    }

    /// Where generated code writes `f` into `inst`: the field, or, for a value
    /// embedded in a record, the field of the stand-in each `path$()` makes on
    /// first use.
    private static String target(String inst, PersistedField f) {
        if (!f.record) return inst + "." + f.fieldName;
        int last = f.fieldName.lastIndexOf('.');
        return last < 0 ? inst + "." + f.fieldName
                : inst + "." + f.fieldName.substring(0, last).replace(".", "$().") + "$()" + f.fieldName.substring(last);
    }

    /// The guard a read of a value embedded in a record needs, empty for any
    /// other field.
    private static String recordEmbeddedGuard(PersistedField f, String inst) {
        if (!f.record || f.embeddedParent == null || f.embeddedParent.length() == 0) return "";
        return embeddedNullCondition(f.embeddedParent.substring(0, f.embeddedParent.length() - 1), inst, true) + " ? null : ";
    }

    /// A type as source can name it. A nested type's binary name has a dollar
    /// where source has a dot.
    private static final String REF_DESCRIPTOR = "Lcom/codename1/orm/Ref;";

    /// A field's generic signature as source names the type, so a builder
    /// setter takes a `Ref<Customer>` rather than a raw `Ref`. Null when there
    /// is no signature, or it names a type variable, which falls back to the
    /// erased type.
    static String genericSourceType(String signature) {
        if (signature == null) return null;
        int[] at = {0};
        String result = genericType(signature, at);
        return result != null && at[0] == signature.length() ? result : null;
    }

    private static String genericType(String sig, int[] at) {
        if (at[0] >= sig.length()) return null;
        char c = sig.charAt(at[0]);
        if (c == '[') {
            at[0]++;
            String component = genericType(sig, at);
            return component == null ? null : component + "[]";
        }
        if (c != 'L') {
            String primitive = c == 'Z' ? "boolean" : c == 'B' ? "byte" : c == 'S' ? "short"
                    : c == 'I' ? "int" : c == 'J' ? "long" : c == 'F' ? "float" : c == 'D' ? "double" : c == 'C' ? "char" : null;
            if (primitive != null) at[0]++;
            return primitive;
        }
        at[0]++;
        StringBuilder out = new StringBuilder();
        while (at[0] < sig.length()) {
            c = sig.charAt(at[0]);
            if (c == ';') { at[0]++; return out.toString(); }
            if (c == '<') {
                at[0]++;
                out.append('<');
                boolean first = true;
                while (at[0] < sig.length() && sig.charAt(at[0]) != '>') {
                    if (!first) out.append(", ");
                    first = false;
                    char wildcard = sig.charAt(at[0]);
                    if (wildcard == '*') { at[0]++; out.append('?'); continue; }
                    if (wildcard == '+' || wildcard == '-') {
                        at[0]++;
                        out.append(wildcard == '+' ? "? extends " : "? super ");
                    }
                    String argument = genericType(sig, at);
                    if (argument == null) return null;
                    out.append(argument);
                }
                if (at[0] >= sig.length()) return null;
                at[0]++;
                out.append('>');
                continue;
            }
            out.append(c == '/' || c == '$' ? '.' : c);
            at[0]++;
        }
        return null;
    }

    private static String sourceType(org.objectweb.asm.Type type) {
        return type.getClassName().replace('$', '.');
    }

    /// The mutable stand-in a generated class writes a record's values into
    /// before it calls the canonical constructor: one field per component, the
    /// @DbTransient ones included, so a copy keeps what the database never saw.
    /// Every write path the generator has targets a field named like the
    /// entity's, and so writes into this unchanged.
    private static void emitRecordFields(StringBuilder sb, EntityClass ec) {
        emitStandIn(sb, ec, "Fields", ec.binaryName, ec.components, "");
        for (Map.Entry<String, List<String[]>> embedded : ec.embeddedComponents.entrySet()) {
            emitStandIn(sb, ec, standIn(embedded.getKey()), ec.embedded.get(embedded.getKey()).replace('$', '.'),
                    embedded.getValue(), embedded.getKey() + ".");
        }
    }

    /// The stand-in for the record embedded at `path`.
    private static String standIn(String path) {
        return "Fields$" + path.replace('.', '$');
    }

    /// A stand-in for `type`, built from `components`. A component that is
    /// itself an embedded record is held as that record's stand-in, made on
    /// first write through the method named like it with a `$` after it, so no
    /// component name can collide with `of` or `build`; it builds to null when
    /// nothing was written into it, which is how a value whose columns are all
    /// null reads back as no value at all.
    private static void emitStandIn(StringBuilder sb, EntityClass ec, String name, String type,
                                    List<String[]> components, String prefix) {
        sb.append("  static final class ").append(name).append(" {\n");
        for (String[] c : components) {
            String nested = ec.embeddedComponents.containsKey(prefix + c[0]) ? standIn(prefix + c[0]) : null;
            sb.append("    ").append(nested != null ? nested : c[1]).append(' ').append(c[0]).append(";\n");
            if (nested != null) {
                sb.append("    ").append(nested).append(' ').append(c[0]).append("$() {\n")
                  .append("      if (").append(c[0]).append(" == null) ").append(c[0]).append(" = new ").append(nested).append("();\n")
                  .append("      return ").append(c[0]).append(";\n    }\n");
            }
        }
        sb.append("    static ").append(name).append(" of(").append(type).append(" r) {\n")
          .append("      ").append(name).append(" s = new ").append(name).append("();\n");
        for (String[] c : components) {
            String nested = ec.embeddedComponents.containsKey(prefix + c[0]) ? standIn(prefix + c[0]) : null;
            sb.append("      s.").append(c[0]).append(" = ");
            if (nested != null) sb.append("r.").append(c[0]).append("() == null ? null : ").append(nested).append(".of(r.").append(c[0]).append("())");
            else sb.append("r.").append(c[0]).append("()");
            sb.append(";\n");
        }
        sb.append("      return s;\n    }\n    ").append(type).append(" build() {\n")
          .append("      return new ").append(type).append("(");
        for (int i = 0; i < components.size(); i++) {
            if (i > 0) sb.append(", ");
            String c = components.get(i)[0];
            if (ec.embeddedComponents.containsKey(prefix + c)) sb.append(c).append(" == null ? null : ").append(c).append(".build()");
            else sb.append(c);
        }
        sb.append(");\n    }\n  }\n");
    }

    /// What a write of a stored value into a value embedded in a record is
    /// prefixed with: a null leaves the stand-in unmade, so a value whose
    /// columns are all null is read as none, as an embedded object is.
    private static String embeddedLeaf(PersistedField f) {
        return f.record && f.embeddedParent != null && f.embeddedParent.length() > 0 ? "if (value != null) " : "";
    }

    private static void emitFieldRead(StringBuilder sb, PersistedField f, String inst) {
        sb.append(recordEmbeddedGuard(f, inst));
        if(f.converter!=null) {
            sb.append("com.codename1.impl.orm.Values.storage(new ").append(f.converter).append("().toDatabase(").append(ref(inst, f)).append("))");return;
        }
        if (f.relation != null && f.record) {
            sb.append("com.codename1.impl.orm.Refs.key(").append(inst).append('.').append(f.relation.field).append("(), ").append(f.relationPart).append(")");
            return;
        }
        if (f.relation != null) {
            sb.append("com.codename1.impl.orm.Models.foreignKey(").append(inst).append(", ")
              .append(f.relation.index).append(", ").append(inst).append('.').append(f.relation.field).append(", ").append(f.relationPart).append(")");
            return;
        }
        switch (f.kind.kind) {
            case ENUM:
                sb.append(ref(inst, f)).append(" == null ? null : ")
                  .append(ref(inst, f)).append(".name()");
                return;
            case STRING: case BYTE_ARRAY:
                // Strings go through Database#execute(String, Object...) as
                // String params; byte[] is passed through unchanged for the
                // platforms that support blob binding (the others raise the
                // documented Database "Blobs aren't supported" error).
                sb.append(ref(inst, f));
                return;
            case INT: case LONG: case SHORT: case BYTE:
                sb.append("Long.valueOf(").append(ref(inst, f)).append(")");
                return;
            case CHAR:
                sb.append("String.valueOf(").append(ref(inst, f)).append(")");
                return;
            case DOUBLE: case FLOAT:
                sb.append("Double.valueOf(").append(ref(inst, f)).append(")");
                return;
            case BOOLEAN:
                sb.append("Long.valueOf(").append(ref(inst, f)).append(" ? 1L : 0L)");
                return;
            case DATE:
                sb.append(ref(inst, f)).append(" == null ? null : Long.valueOf(")
                        .append(ref(inst, f)).append(".getTime())");
                return;
            case PROPERTY:
                emitPropertyRead(sb, f, inst);
                return;
            default:
                sb.append("null");
        }
    }

    private static void emitPropertyRead(StringBuilder sb, PersistedField f, String inst) {
        String elem = f.kind.elementBinaryName;
        if ("java.lang.String".equals(elem)) {
            sb.append(ref(inst, f)).append(".get()");
        } else if ("java.lang.Integer".equals(elem) || "java.lang.Long".equals(elem)
                || "java.lang.Short".equals(elem) || "java.lang.Byte".equals(elem)) {
            sb.append(ref(inst, f)).append(".get() == null ? null : Long.valueOf(((Number) ")
                    .append(ref(inst, f)).append(".get()).longValue())");
        } else if ("java.lang.Double".equals(elem) || "java.lang.Float".equals(elem)) {
            sb.append(ref(inst, f)).append(".get() == null ? null : Double.valueOf(((Number) ")
                    .append(ref(inst, f)).append(".get()).doubleValue())");
        } else if ("java.lang.Boolean".equals(elem)) {
            sb.append(ref(inst, f)).append(".get() == null ? null : Long.valueOf(Boolean.TRUE.equals(")
                    .append(ref(inst, f)).append(".get()) ? 1L : 0L)");
        } else if ("java.util.Date".equals(elem)) {
            sb.append(ref(inst, f)).append(".get() == null ? null : Long.valueOf(((java.util.Date) ")
                    .append(ref(inst, f)).append(".get()).getTime())");
        } else {
            sb.append(ref(inst, f)).append(".get() == null ? null : String.valueOf(")
                    .append(ref(inst, f)).append(".get())");
        }
    }

    private static void emitFieldWrite(StringBuilder sb, PersistedField f, String inst,
                                       String row, String idx) {
        if(f.converter!=null) {
            String read=row+(f.kind.kind==PropertyTypeKind.Kind.BYTE_ARRAY?".getBlob(":".getString(")+idx+")";
            sb.append(target(inst, f)).append(" = new ").append(f.converter).append("().fromDatabase(").append(storageConversion(f.kind.binaryName,read)).append(");\n");return;
        }
        if (f.relation != null) return;
        switch (f.kind.kind) {
            case ENUM:
                sb.append("                String _enum = ").append(row).append(".getString(").append(idx).append(");\n")
                  .append("                ").append(target(inst, f)).append(" = _enum == null ? null : ")
                  .append(f.kind.binaryName).append(".valueOf(_enum);\n");
                return;
            case STRING:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getString(").append(idx).append(");\n");
                return;
            case INT:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getInteger(").append(idx).append(");\n");
                return;
            case LONG:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getLong(").append(idx).append(");\n");
                return;
            case SHORT:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getShort(").append(idx).append(");\n");
                return;
            case BYTE:
                sb.append("                ").append(target(inst, f))
                        .append(" = (byte) ").append(row).append(".getInteger(").append(idx).append(");\n");
                return;
            case CHAR:
                sb.append("                String _s = ").append(row).append(".getString(").append(idx).append(");\n");
                sb.append("                ").append(target(inst, f))
                        .append(" = (_s == null || _s.length() == 0) ? '\\0' : _s.charAt(0);\n");
                return;
            case DOUBLE:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getDouble(").append(idx).append(");\n");
                return;
            case FLOAT:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getFloat(").append(idx).append(");\n");
                return;
            case BOOLEAN:
                sb.append("                ").append(target(inst, f))
                        .append(" = ").append(row).append(".getInteger(").append(idx).append(") != 0;\n");
                return;
            case DATE:
                sb.append("                ").append(target(inst, f))
                        .append(" = new java.util.Date(").append(row).append(".getLong(").append(idx).append("));\n");
                return;
            case BYTE_ARRAY:
                // Most cn1 ports do not support getBlob universally; fall back
                // to base64 over getString -- the insert path uses execute()
                // which throws on byte[] anyway. Future enhancement.
                sb.append("                String _b64 = ").append(row).append(".getString(").append(idx).append(");\n");
                sb.append("                ").append(target(inst, f))
                        .append(" = (_b64 == null) ? null : com.codename1.util.Base64.decode(_b64.getBytes());\n");
                return;
            case PROPERTY:
                emitPropertyWrite(sb, f, inst, row, idx);
                return;
            default:
                return;
        }
    }

    private static void emitPropertyWrite(StringBuilder sb, PersistedField f, String inst,
                                          String row, String idx) {
        String elem = f.kind.elementBinaryName;
        if ("java.lang.String".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(")
                    .append(row).append(".getString(").append(idx).append("));\n");
        } else if ("java.lang.Character".equals(elem)) {
            sb.append(target(inst, f)).append(".set(com.codename1.impl.orm.Values.asCodeUnitObject(").append(row).append(".getString(").append(idx).append(")));\n");
        } else if ("java.lang.Integer".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Integer.valueOf(")
                    .append(row).append(".getInteger(").append(idx).append(")));\n");
        } else if ("java.lang.Long".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Long.valueOf(")
                    .append(row).append(".getLong(").append(idx).append(")));\n");
        } else if ("java.lang.Short".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Short.valueOf(")
                    .append(row).append(".getShort(").append(idx).append(")));\n");
        } else if ("java.lang.Byte".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Byte.valueOf((byte) ")
                    .append(row).append(".getInteger(").append(idx).append(")));\n");
        } else if ("java.lang.Double".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Double.valueOf(")
                    .append(row).append(".getDouble(").append(idx).append(")));\n");
        } else if ("java.lang.Float".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Float.valueOf(")
                    .append(row).append(".getFloat(").append(idx).append(")));\n");
        } else if ("java.lang.Boolean".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(Boolean.valueOf(")
                    .append(row).append(".getInteger(").append(idx).append(") != 0));\n");
        } else if ("java.util.Date".equals(elem)) {
            sb.append("                ").append(target(inst, f)).append(".set(new java.util.Date(")
                    .append(row).append(".getLong(").append(idx).append(")));\n");
        } else {
            sb.append("                ").append(target(inst, f)).append(".set((")
                    .append(elem).append(") ").append(row).append(".getString(").append(idx).append("));\n");
        }
    }

    private static void emitIdAssign(StringBuilder sb, PersistedField id, String inst, String idVar) {
        switch (id.kind.kind) {
            case LONG:
                sb.append("                ").append(target(inst, id))
                        .append(" = ").append(idVar).append(";\n");
                return;
            case INT:
                sb.append("                ").append(target(inst, id))
                        .append(" = (int) ").append(idVar).append(";\n");
                return;
            case SHORT:
                sb.append("                ").append(target(inst, id))
                        .append(" = (short) ").append(idVar).append(";\n");
                return;
            case STRING:
                sb.append("                ").append(target(inst, id))
                        .append(" = String.valueOf(").append(idVar).append(");\n");
                return;
            case PROPERTY:
                String elem = id.kind.elementBinaryName;
                if ("java.lang.Long".equals(elem)) {
                    sb.append("                ").append(target(inst, id))
                            .append(".set(Long.valueOf(").append(idVar).append("));\n");
                } else if ("java.lang.Integer".equals(elem)) {
                    sb.append("                ").append(target(inst, id))
                            .append(".set(Integer.valueOf((int) ").append(idVar).append("));\n");
                } else if ("java.lang.String".equals(elem)) {
                    sb.append("                ").append(target(inst, id))
                            .append(".set(String.valueOf(").append(idVar).append("));\n");
                }
                return;
            default:
                return;
        }
    }

    private static boolean hasPublicNoArgConstructor(AnnotatedClass cls) {
        for (MethodInfo m : cls.getMethods()) {
            if (m.isConstructor() && m.isPublic() && "()V".equals(m.getDescriptor())) {
                return true;
            }
        }
        return false;
    }

    /// One that generated code can call as it is.
    private static boolean hasPlainConstructor(AnnotatedClass cls) {
        for (MethodInfo m : cls.getMethods()) {
            if (m.isConstructor() && m.isPublic() && "()V".equals(m.getDescriptor())) {
                return m.getExceptions().isEmpty();
            }
        }
        return false;
    }

    private static String simpleName(String binary) {
        int dot = binary.lastIndexOf('.');
        return dot < 0 ? binary : binary.substring(dot + 1);
    }

    private static String escape(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length() + 4);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\');
            b.append(c);
        }
        return b.toString();
    }

    // ---------------------------------------------------------------
    // Accumulator types
    // ---------------------------------------------------------------

    static final class FieldPath {
        final FieldInfo field;final String path,prefix,declaringType;
        /// The class that really declares the field. Differs from declaringType
        /// inside an embeddable, where declaringType is the class holding the
        /// embedded value and this is the embeddable itself.
        final String owner;
        FieldPath(FieldInfo field,String path,String prefix,String declaringType,String owner) { this.field=field;this.path=path;this.prefix=prefix;this.declaringType=declaringType;this.owner=owner; }
    }

    static final class RelationField {
        String field, descriptor, target, mappedBy, columnName, table, ownerColumn, targetColumn,kind,declaringType,elementType="";
        String mapKey="",orderColumn="",orderBy="",mapKeyType="";
        /// What a record's component holds: ref, optional, list or set. Empty
        /// for a class, which holds the value itself.
        String holder="";
        boolean many,lazy,orphan,nullable,unique,element;
        int cascade,index,column=-1;
    }

    static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }
    static boolean validSearchIndex(String index) {
        if (index.length() == 0 || index.charAt(0) == '-' || index.charAt(0) == '_') return false;
        for (int i = 0; i < index.length(); i++) {
            char c = index.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '_')) return false;
        }
        return true;
    }
    static final class EntityClass {
        String binaryName;
        /// A record: built through its canonical constructor and never written.
        boolean record,publicType;
        /// A record's components in constructor order: name, source type.
        final List<String[]> components=new ArrayList<String[]>();
        String parent,hierarchyRoot,discriminatorValue;
        boolean abstractClass;
        final List<String> discriminators=new ArrayList<String>();
        final Set<String> queryFields=new LinkedHashSet<String>(),queryRelations=new LinkedHashSet<String>();
        String packageName;
        String simpleName;
        String daoBinaryName;
        String daoSimpleName;
        String tableName;
        /// @Searchable: the search index name, or null.
        String searchIndex;
        /// @Synced: the name in the sync protocol, or null.
        String syncName;
        boolean syncClientWins;
        final Set<String> syncCounters=new LinkedHashSet<String>();
        int generation;
        String generator;
        PersistedField idField;
        String embeddedId;
        final List<PersistedField> idFields=new ArrayList<PersistedField>();
        final Map<String,String> embedded=new LinkedHashMap<String,String>();
        /// A record entity's embedded records, by path: each one's components
        /// in constructor order, name and source type.
        final Map<String,List<String[]>> embeddedComponents=new LinkedHashMap<String,List<String[]>>();
        final String[] callbacks=new String[7];
        final List<AnnotationValues> indexes=new ArrayList<AnnotationValues>();
        final List<RelationField> relations = new ArrayList<RelationField>();
        final List<PersistedField> fields = new ArrayList<PersistedField>();
        /// Every non-public field the generated code reads or writes, as
        /// {declaring class internal name, field name, descriptor}. The
        /// generated source is compiled against copies of those classes with the
        /// fields made public, and OrmEnhancer then routes each access through a
        /// static accessor it weaves into the declaring class.
        final List<String[]> hiddenFields = new ArrayList<String[]>();
        /// Every non-public lifecycle callback, as {declaring class internal
        /// name, method name, "private" or "virtual"}. Exposed to the generated
        /// source the same way as #hiddenFields; the accessor OrmEnhancer weaves
        /// calls a private method directly and any other one virtually, so an
        /// override still runs.
        final List<String[]> hiddenCallbacks = new ArrayList<String[]>();
    }

    static final class PersistedField {
        String fieldName;
        /// Declared by a record, so read through the accessor named like it.
        boolean record;
        String embeddedParent;
        String converter,domainType,declaringType;
        /// Attribute.TEMPORAL_DATE or TEMPORAL_TIMESTAMP for a @Temporal field, else 0.
        int temporal;
        boolean discriminator,primitive;
        String javaType;
        String columnName;
        String sqlType;
        boolean nullable;
        boolean declaredRequired;
        boolean isId;
        boolean autoIncrement;
        boolean version;
        boolean tenant;
        /// @SortKey: the sort key of a two-column identifier in a document store.
        boolean sortKey;
        /// @SearchField: indexed in the search document.
        boolean searchField;
        /// @SyncedFile: refers to a file that syncs beside the rows.
        boolean syncFile;
        boolean unique;
        /// @Column(insertable/updatable); both true unless the developer said otherwise.
        boolean insertable = true, updatable = true;
        /// @Column(collation), or null.
        String collation;
        RelationField relation;
        int relationPart;
        PropertyTypeKind kind;
        /// @Column(type) as the developer wrote it, or null when absent.
        String explicitSqlType;
        /// The portable column kind, as one of the constants on
        /// `com.codename1.db.sql.Dialect`. Backend flavour only.
        int dialectKind;
        /// Whether the field's type is a boxed reference rather than a
        /// primitive, which is what decides whether it can hold null.
        boolean boxed;
    }
}
