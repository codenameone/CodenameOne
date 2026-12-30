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
package com.codename1.impl.javase;

import com.codename1.components.ToastBar;
import com.codename1.impl.CodenameOneImplementation;
import com.codename1.impl.javase.util.MavenUtils;
import com.codename1.payment.PurchaseCallback;
import com.codename1.push.PushCallback;
import com.codename1.push.PushContent;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Timer;
import java.util.TimerTask;
import java.util.prefs.Preferences;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class Executor {
    
    private static Class c;
    private static Object app;
    
    // Watches source code for changes and rebuilds on demand.  This should only be used
    // when combined with Hotswap Agent.
    // https://github.com/HotswapProjects/HotswapAgent
    private static SourceChangeWatcher sourceWatcher;
    private static final List<CSSWatcher> cssWatchers = new ArrayList<CSSWatcher>();
    
    private final static boolean IS_MAC;
    private final static boolean isWindows;
    private final static boolean isDebug;
    private final static boolean usingHotswapAgent;
    static {
        String n = System.getProperty("os.name");
        if (n != null && n.startsWith("Mac")) {
            IS_MAC = true;
            if (System.getProperty("apple.laf.useScreenMenuBar") == null) {
                System.setProperty("apple.laf.useScreenMenuBar", "true");
            }
            System.setProperty("com.apple.mrj.application.apple.menu.about.name", "Codename One GUIBuilder");
            System.setProperty("apple.eawt.quitStrategy", "CLOSE_ALL_WINDOWS");
        } else {
            IS_MAC = false;
        }
        isWindows = File.separatorChar == '\\';  
        
        List<String> inputArgs = java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments();
        isDebug = inputArgs.toString().indexOf("-agentlib:jdwp") > 0;
        usingHotswapAgent = inputArgs.toString().indexOf("-XX:HotswapAgent") > 0;
    }
    
    /**
     * Returns the Java version as an int value.
     *
     * @return the Java version as an int value (8, 9, etc.)
     * @since 7.0
     */
    private static int getJavaVersion() {
        String version = System.getProperty("java.version");
        if (version.startsWith("1.")) {
            version = version.substring(2);
        }
        // Allow these formats:
        // 1.8.0_72-ea
        // 9-ea
        // 9
        // 9.0.1
        int dotPos = version.indexOf('.');
        int dashPos = version.indexOf('-');
        return Integer.parseInt(version.substring(0,
                dotPos > -1 ? dotPos : dashPos > -1 ? dashPos : version.length()));
    }
    
    static void setMacApplicationEventHandled(Object event, boolean handled) {
        if (event != null) {
            try {
                Method setHandledMethod = event.getClass().getDeclaredMethod("setHandled", new Class[] { boolean.class });

                setHandledMethod.invoke(event, new Object[] { Boolean.valueOf(handled) });
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        }
    }
   
    public static void main(String[] args) throws Exception {
        main(Simulator.class, args);
    }
    
    
    public static void main(final Class launcherClass, final String[] argv) throws Exception {
        // Mark that we are launching the interactive simulator. Only in this
        // context does the persisted "Single Window Mode" preference take
        // effect (see JavaSEPort.computeUseAppFrame). The default shell is the
        // standalone device simulator; Single Window mode is opt-in via the
        // Device menu. We intentionally do NOT force cn1.simulator.useAppFrame
        // here anymore so the standalone simulator is the out-of-the-box mode.
        if (System.getProperty("cn1.simulator.interactiveSimulator", null) == null) {
            System.setProperty("cn1.simulator.interactiveSimulator", "true");
        }
        if(IS_MAC) {
            
            if (getJavaVersion() >= 9) {
                // JDK9 replaces eawt with standard APIs
                // https://bugs.openjdk.java.net/browse/JDK-8048731
                if (Desktop.isDesktopSupported()) {
                    try {
                        Class quitHandlerClass = Class.forName("java.awt.desktop.QuitHandler");
                        Method setQuitHandler = Desktop.class.getDeclaredMethod("setQuitHandler", new Class[]{ quitHandlerClass });
                        Object quitProxy = Proxy.newProxyInstance(Executor.class.getClassLoader(), new Class[]{ quitHandlerClass }, new InvocationHandler() {
                            public Object invoke(Object o, Method method, Object[] os) throws Throwable {
                                if (method.getName().equals("handleQuitRequestWith")) {
                                    Class quitResponseClass = Class.forName("java.awt.desktop.QuitResponse");
                                    Method cancelQuit = quitResponseClass.getDeclaredMethod("cancelQuit", new Class[0]);
                                    cancelQuit.invoke(os[1], new Object[0]);
                                    exit();
                                    
                                }
                                return null;
                            }
                        });
                        
                        setQuitHandler.invoke(Desktop.getDesktop(), new Object[]{quitProxy});
                        


                    } catch (Throwable t) {
                        t.printStackTrace();
                    }
                }
                    
            } else {
            
                try {
                    Class applicationClass = Class.forName("com.apple.eawt.Application");

                    Object macApp = applicationClass.getConstructor((Class[])null).newInstance((Object[])null);

                    Class applicationListenerClass = Class.forName("com.apple.eawt.ApplicationListener");

                    Method addListenerMethod = applicationClass.getDeclaredMethod("addApplicationListener", new Class[] { applicationListenerClass });

                    Object proxy = Proxy.newProxyInstance(Executor.class.getClassLoader(), new Class[] { applicationListenerClass }, 
                            new InvocationHandler() {
                        public Object invoke(Object o, Method method, Object[] os) throws Throwable {
                            if(method.getName().equals("handleQuit")) {
                                setMacApplicationEventHandled(os[0], true);
                                exit();
                                return null;
                            }
                            
                            return null;
                        }
                    });

                    addListenerMethod.invoke(macApp, new Object[] { proxy });


                } catch(Throwable t) {
                    t.printStackTrace();
                }    
            }
        } 
        
        setProxySettings();

        final Properties p = new Properties();
        String currentDir = System.getProperty("user.dir");
        File props = new File(currentDir, "codenameone_settings.properties");
        if (!props.exists()) {
            // Ask the project model where the settings live: `common/` for a
            // Maven application, the root for Ant and Gradle. Everything else in
            // the simulator resolves paths against user.dir, so it is moved to
            // the project directory, as it always was for Maven's `common/`.
            File located = SimulatorProject.settingsFile();
            if (located.exists()) {
                System.setProperty("user.dir", located.getParentFile().getAbsolutePath());
                currentDir = System.getProperty("user.dir");
                props = new File(currentDir, "codenameone_settings.properties");
            }
        }
        
        if(props.exists()) {
            FileInputStream f = null;
            try {
                f = new FileInputStream(props);
                p.load(f);
                f.close();
            } catch (Exception ex) {
            } finally {
                try {
                    f.close();
                } catch (IOException ex) {
                }
            }

        } else {
            System.out.println("Cannot find codenameone_settings.properties at "+props);
        }

        final File fProps = props;
            SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    String packageName = p.getProperty("codename1.packageName");
                    String mainName = p.getProperty("codename1.mainName");
                    if(argv.length > 1) {
                        if(argv[1].equalsIgnoreCase("-force") || packageName == null) {
                            c = Class.forName(argv[0]);
                        } else {
                            c = Class.forName(packageName + "." + mainName);
                        }
                    } else {
                        if(packageName == null || System.getenv("FORCE_CLASS") != null) {
                            c = Class.forName(argv[0]);
                        } else {
                            c = Class.forName(packageName + "." + mainName);
                        }
                    }
                    try {
                        Method m = c.getDeclaredMethod("main", String[].class);
                        m.invoke(null, new Object[]{null});
                    } catch (NoSuchMethodException noMain) {
                        try {
                            Method m = c.getDeclaredMethod("startApp");
                            m.invoke(c.newInstance());
                        } catch (NoSuchMethodException noStartApp) {
                            if (Display.isInitialized()) {
                                Display.deinitialize();
                            }
                            final Method m = c.getMethod("init", Object.class);
                            if(m.getExceptionTypes() != null && m.getExceptionTypes().length > 0) {
                                System.err.println("ERROR: the init method can't declare a throws clause");
                                System.exit(1);
                            }
                            app = c.newInstance();
                            CodenameOneImplementation.setCurrentApplicationInstance(app);

                            if(app instanceof PushCallback) {
                                CodenameOneImplementation.setPushCallback((PushCallback)app);
                            }
                            if(app instanceof PurchaseCallback) {
                                CodenameOneImplementation.setPurchaseCallback((PurchaseCallback)app);
                            }
                            Display.init(null);
                            if (CSSWatcher.isSupported()) {
                                // Delay the starting of the CSS watcher to avoid compiling the CSS file while the theme is being loaded.
                                final int simulatorReloadVersion = Integer.parseInt(System.getProperty("reload.simulator.count", "0"));
                                for (final String themePrefix : CSSWatcher.scanForThemePrefixes()) {
                                    final Timer timer = new Timer(true);
                                    TimerTask tt = new TimerTask() {
                                        @Override
                                        public void run() {
                                            try {
                                                int currentReloadVersion = Integer.parseInt(System.getProperty("reload.simulator.count", "0"));
                                                if (currentReloadVersion != simulatorReloadVersion) {
                                                    return;
                                                }
                                                System.out.println("Starting CSS Watcher for prefix " + themePrefix);
                                                CSSWatcher cssWatcher = new CSSWatcher(themePrefix);
                                                if (!registerCSSWatcher(cssWatcher, simulatorReloadVersion)) {
                                                    cssWatcher.stop();
                                                    return;
                                                }
                                                cssWatcher.start();
                                            } finally {
                                                timer.cancel();
                                            }
                                        }
                                    };
                                    timer.schedule(tt, 2000);
                                }

                            } else {
                                // A project that uses CSS, launched without the
                                // compiler (an Ant project, a hand-rolled launch):
                                // one line, here rather than per theme prefix.
                                CSSWatcher.reportIfUnavailable();
                            }

                            //if (isDebug && usingHotswapAgent) {
                            // A Gradle launch may carry none of the system
                            // properties isRunningInMaven() keys on; the project
                            // layout says it is a build-tool project all the same,
                            // and SourceChangeWatcher recompiles it with Gradle.
                            if ((MavenUtils.isRunningInMaven() || SimulatorProject.isGradle()) && MavenUtils.isRunningInJDK()) {
                                // In debug mode, when the Hotswap Agent is present, the simulator
                                // will monitor all the source files for changes, and automatically
                                // trigger a re-compile - then hotswap the classes.
                                // The easiest way to enable this is to 
                                // Use the DCEVM JDK as the JDK for the project, and add -XX:HotswapAgent=core
                                // to the VM options.
                                // https://github.com/HotswapProjects/HotswapAgent
                                // https://github.com/TravaOpenJDK/trava-jdk-11-dcevm/releases
                                // 
                                startSourceWatcher(fProps, launcherClass);
                                if (sourceWatcher != null) {
                                    sourceWatcher.setApp(app);
                                }
                            } else {
                                System.out.println("Hotswap Agent not detected. To enable enhanced live class reloading feature, run with DCEVM JDK and add -XX:HotswapAgent=core to the VM options");

                            }
                            
                            if (!MavenUtils.isRunningInJDK() && System.getProperty("cn1.jdk.warning", null) == null) {
                                Preferences pref = Preferences.userNodeForPackage(JavaSEPort.class);
                                boolean showJDKWarning = pref.getBoolean("showJDKWarning", true);
                                if(showJDKWarning) {
                                    System.getProperty("cn1.jdk.warning", "true");
                                    JLabel message =
                                            new JLabel("<html><p style='width:400px'>You are currently running inside Java Runtime environment that does not include development tools.  Some features, such as hot-reload require a full JDK and will be disabled.  \n\nPlease change your JAVA_HOME to be a full JDK.\n\n Your current JAVA_HOME is " + System.getProperty("java.home") + "</p></html>");
                                    JPanel panel = new JPanel(new BorderLayout());
                                    panel.add(message, BorderLayout.CENTER);
                                    JCheckBox dontShowAgain = new JCheckBox("Don't Show this Again");
                                    panel.add(dontShowAgain, BorderLayout.SOUTH);
                                    JOptionPane.showMessageDialog(null, panel);
                                    if (dontShowAgain.isSelected()) {
                                        pref.putBoolean("showJDKWarning", false);
                                    }
                                }
                            }
                            
                            Display.getInstance().callSerially(new Runnable() {
                                @Override
                                public void run() {
                                    try {
                                        // JavaSEPort.init() already loads
                                        // com.codename1.generated.svg.SVGRegistry reflectively
                                        // when it's on the classpath, so no per-Executor
                                        // install is needed here.
                                        invokeLifecycle(m, "init(Object)", new Object[]{null});
                                        Method start = c.getMethod("start", new Class[0]);
                                        if(start.getExceptionTypes() != null && start.getExceptionTypes().length > 0) {
                                            System.err.println("ERROR: the start method can't declare a throws clause");
                                            System.exit(1);
                                        }
                                        invokeLifecycle(start, "start()", new Object[0]);
                                    } catch (NoSuchMethodException err) {
                                        System.out.println("Couldn't find a main or a startup in " + argv[0]);
                                    } catch (InvocationTargetException err) {
                                        err.getTargetException().printStackTrace();
                                        System.exit(1);
                                    } catch (Exception err) {
                                        err.printStackTrace();
                                        System.exit(1);
                                    }

                                    String reloadForm = System.getProperty("rad.reload.form");
                                    if (reloadForm != null) {
                                        System.clearProperty("rad.reload.form");
                                        try {
                                            Class formControllerClass = Class.forName(reloadForm);
                                            Class applicationController = Class.forName("com.codename1.rad.controllers.ApplicationController");

                                            Field applicationControllerInstanceField = applicationController.getField("instance");
                                            Object applicationControllerInstance = applicationControllerInstanceField.get(null);
                                            if (applicationControllerInstance != null) {
                                                Class controllerClass = Class.forName("com.codename1.rad.controllers.Controller");
                                                Constructor formControllerConstructor = formControllerClass.getConstructor(new Class[]{controllerClass});
                                                Object formControllerInstance = formControllerConstructor.newInstance(applicationControllerInstance);

                                                Method show = formControllerClass.getMethod("show");
                                                show.invoke(formControllerInstance);

                                                Timer timer = new Timer();
                                                TimerTask timerTask = new TimerTask() {

                                                    @Override
                                                    public void run() {
                                                        Display.getInstance().callSerially(new Runnable() {

                                                            @Override
                                                            public void run() {
                                                                ToastBar.showInfoMessage("Hot Reload 'Reload Current Form' mode is active. Disable this in the Tools > Hot Reload menu.");
                                                            }
                                                        });
                                                    }
                                                };

                                                timer.schedule(timerTask, 1500);

                                            }
                                        } catch (Exception ex) {
                                            ex.printStackTrace();
                                        }
                                    }
                                }
                            });
                        }
                    }
                } catch(Exception err) {
                    err.printStackTrace();
                    System.exit(1);
                }
            }
        });
    }

    public static void stopApp(){
        if(c != null && app != null){
            try {
                Method stop = c.getMethod("stop", new Class[0]);
                if(stop.getExceptionTypes() != null && stop.getExceptionTypes().length > 0) {
                    System.err.println("ERROR: the stop method can't declare a throws clause");
                    System.exit(1);
                }
                invokeLifecycle(stop, "stop()", new Object[0]);
            } catch (Exception ex) {
                ex.printStackTrace();
            } 
        }
    }

    static boolean registerCSSWatcher(CSSWatcher cssWatcher, int simulatorReloadVersion) {
        synchronized (cssWatchers) {
            int currentReloadVersion = Integer.parseInt(System.getProperty("reload.simulator.count", "0"));
            if (currentReloadVersion != simulatorReloadVersion) {
                return false;
            }
            cssWatchers.add(cssWatcher);
            return true;
        }
    }

    public static void cleanupForSimulatorReload() {
        List<CSSWatcher> watchersToStop;
        synchronized (cssWatchers) {
            watchersToStop = new ArrayList<CSSWatcher>(cssWatchers);
            cssWatchers.clear();
        }
        for (CSSWatcher cssWatcher : watchersToStop) {
            cssWatcher.stop();
        }
        if (sourceWatcher != null) {
            sourceWatcher.stop();
            sourceWatcher = null;
        }
        // The wearable listeners belong to the app instance being replaced. They live in a static
        // list this reload does not touch, so without clearing them every later event reached the
        // OLD instance as well as the new one -- side effects twice over, callbacks into a screen
        // that no longer exists, and the dead instance kept reachable so it never collected.
        //
        // Reflective because the JavaSE port must not hard-depend on the wearable API: a build that
        // strips it, or an older core on the classpath, would otherwise fail to reload at all.
        try {
            Class<?> wearable = Class.forName("com.codename1.wearable.WearableConnection");
            wearable.getMethod("resetForReload").invoke(null);
        } catch (ClassNotFoundException noWearableApi) {
            // Nothing registered wearable listeners in this build.
        } catch (Throwable ex) {
            com.codename1.io.Log.p("Wearable listeners could not be reset on reload: " + ex);
        }
    }

    /// The simulator runs every lifecycle callback with blocking disabled, so a modal Dialog,
    /// invokeAndBlock() or addToQueueAndWait() inside one fails here, at the line that does it,
    /// instead of racing the platform on a device.
    ///
    /// On a phone the OS calls these methods itself and expects them to return: start() is also
    /// how a notification tap or a provisioning intent brings the app forward, and a push can
    /// arrive while start() is still blocked. Code that blocks there works in the simulator and
    /// crashes intermittently on devices, which is the hardest kind of bug to diagnose -- so the
    /// simulator refuses it outright rather than warning.
    ///
    /// Off the EDT invokeWithoutBlocking cannot guard anything (invokeAndBlock does not block
    /// there), so the call simply runs. That is the case for stop() and destroy(), which the
    /// simulator calls from the Swing thread; they go through here so they are covered the day
    /// they move onto the EDT, and the message names only the callbacks actually guarded.
    static Object invokeLifecycle(final Method m, final String name, final Object[] args) throws Exception {
        final Object[] result = new Object[1];
        final Exception[] err = new Exception[1];
        Display.getInstance().invokeWithoutBlocking(new Runnable() {
            @Override
            public void run() {
                try {
                    result[0] = m.invoke(app, args);
                } catch (Exception ex) {
                    err[0] = ex;
                }
            }
        }, lifecycleBlockingMessage(name));
        if (err[0] != null) {
            throw err[0];
        }
        return result[0];
    }

    static String lifecycleBlockingMessage(String name) {
        return "A blocking call was made inside " + name + ". Modal Dialog.show(), "
                + "invokeAndBlock(), NetworkManager.addToQueueAndWait() and other blocking calls "
                + "are not allowed in the lifecycle methods init and start: the OS "
                + "calls them on every launch and resume, including when a notification or another "
                + "app brings yours forward, and a push can arrive while they are blocked. Such code "
                + "fails intermittently on devices. Move it to Lifecycle.onReady(boolean), which runs "
                + "after start() returns, or schedule it with CN.callSerially().";
    }

    public static void destroyApp(){
        if(c != null && app != null){
            try {
                Method stop = c.getMethod("destroy", new Class[0]);
                invokeLifecycle(stop, "destroy()", new Object[0]);
            } catch (Exception ex) {
                ex.printStackTrace();
            } 
        }
    }
    
    public static void startApp(){
        if(c != null && app != null){
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    try {
                        Method start = c.getMethod("start", new Class[0]);
                        if(start.getExceptionTypes() != null && start.getExceptionTypes().length > 0) {
                            System.err.println("ERROR: the start method can't declare a throws clause");
                            System.exit(1);
                        }
                        invokeLifecycle(start, "start()", new Object[0]);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    } 
                }
               
            });
        }    
    }

    
    
    public static void registerForPush(final String key){
        if(c != null && app != null){
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    try {
                        Method registeredForPush = c.getDeclaredMethod("registeredForPush", String.class);
                        registeredForPush.invoke(app, key);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    } 
                }
            });
        }
    
    }

    public static void pushRegistrationError(final String message, final int code){
        if(c != null && app != null){
            Display.getInstance().callSerially(new Runnable() {
                @Override
                public void run() {
                    try {
                        Method pushRegistrationError = c.getDeclaredMethod("pushRegistrationError", String.class, Integer.class);
                        pushRegistrationError.invoke(app, message, code);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    } 
                }               
            });
        }
    }
    


    public static void push(final String message, final int type){
        if(c != null && app != null){
            // Through PushDispatcher, as on the devices, so the simulator holds a push while a
            // blocking call is in progress exactly as a phone does.
            com.codename1.impl.PushDispatcher.dispatch(new Runnable() {
                @Override
                public void run() {
                    try {
                        String messageBody = message;
                        Element messageBodyEl = null;
                        String messageType = "" + type;
                        byte messageTypeByte = (byte) type;
                        if (type == 99) {
                            
                            try {
                                DocumentBuilderFactory factory
                                        = DocumentBuilderFactory.newInstance();
                                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                                factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
                                DocumentBuilder builder = factory.newDocumentBuilder();
                                if (!messageBody.startsWith("<?xml")) {
                                    messageBody = "<?xml version=\"1.0\"?>" + messageBody;
                                }
                                ByteArrayInputStream input = new ByteArrayInputStream(
                                        messageBody.getBytes("UTF-8"));
                                Document doc = builder.parse(input);
                                Element root = doc.getDocumentElement();
                                messageType = "1";
                                messageTypeByte = 1;
                                if (root.hasAttribute("type")) {
                                    messageTypeByte = (byte) Integer.parseInt(root.getAttribute("type"));
                                    messageType = "" + messageTypeByte;
                                }
                                messageBody = "";
                                if (root.hasAttribute("body")) {
                                    messageBody = root.getAttribute("body");
                                }
                                messageBodyEl = root;
                            } catch (Exception x) {
                                System.err.println("Failed to parse XML messagse body");
                                x.printStackTrace();
                                return;

                            }

                        }

                        Method push = c.getDeclaredMethod("push", String.class);
                        String[] actionIds = null;
                        String[] actionLabels = null;
                        java.awt.Image image;
                        javax.swing.ImageIcon imageIcon = null;
                        PushContent.reset();
                        if (messageBodyEl != null) {
                            // This was an XML request
                            NodeList images = messageBodyEl.getElementsByTagName("img");
                            if (images.getLength() > 0) {
                                Element img = (Element) images.item(0);

                                PushContent.setImageUrl(img.getAttribute("src"));
                                if (!img.getAttribute("src").startsWith("https://")) {
                                    System.err.println("Push message includes image attachment at non-secure URL.  Image will not be displayed on iOS.  Make sure all image attachments use https://");
                                }
                                image = javax.imageio.ImageIO.read(new java.net.URL(img.getAttribute("src")));
                                imageIcon = new javax.swing.ImageIcon(fitImage(image, 512, 512));
                                JavaSEPort.instance.checkRichPushBuildHints();
                            }
                            if (messageBodyEl.hasAttribute("category")) {
                                PushContent.setCategory(messageBodyEl.getAttribute("category"));
                                JavaSEPort.instance.checkRichPushBuildHints();
                                try {
                                    Method getPushActionCategories = c.getDeclaredMethod("getPushActionCategories", new Class[0]);
                                    Class pushActionCategoryCls = c.getClassLoader().loadClass("com.codename1.push.PushActionCategory");
                                    Method getCategoryId = pushActionCategoryCls.getDeclaredMethod("getId", new Class[0]);
                                    Object foundCategory = null;
                                    if (getPushActionCategories != null) {
                                        Object[] categories = (Object[])getPushActionCategories.invoke(app, new Object[0]);
                                        if (categories != null) {
                                            for (Object category : categories) {
                                                if (messageBodyEl.getAttribute("category").equals(getCategoryId.invoke(category, new Object[0]))) {
                                                    foundCategory = category;
                                                    break;
                                                }
                                            }
                                        }
                                    }
                                    if (foundCategory != null) {
                                        Method getActions = pushActionCategoryCls.getDeclaredMethod("getActions", new Class[0]);
                                        Object[] actions = (Object[])getActions.invoke(foundCategory, new Object[0]);
                                        actionIds = new String[actions.length];
                                        actionLabels = new String[actions.length];
                                        Class pushActionCls = c.getClassLoader().loadClass("com.codename1.push.PushAction");
                                        Method getActionId = pushActionCls.getDeclaredMethod("getId", new Class[0]);
                                        Method getActionTitle = pushActionCls.getDeclaredMethod("getTitle", new Class[0]);
                                        Method getActionIcon = pushActionCls.getDeclaredMethod("getIcon", new Class[0]);
                                        for (int i=0; i<actions.length; i++) {
                                            actionIds[i] = (String)getActionId.invoke(actions[i], new Object[0]);
                                            actionLabels[i] = (String)getActionTitle.invoke(actions[i], new Object[0]);
                                        }
                                    }
                                    
                                } catch (Exception ex) {
                                    ex.printStackTrace();
                                }
                                
                                
                            }

                        }
                        
                        
                        

                        String[] parts = null;
                        int result = 0;
                        Display.getInstance().setProperty("pushType", ""+messageTypeByte);
                        switch (messageTypeByte) {
                            case 0:
                            case 1:
                                PushContent.setBody(messageBody);
                                PushContent.setType(1);
                                
                                if (Display.getInstance().isMinimized()) {
                                    
                                    if (actionIds != null) {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, messageBody, messageBody, 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, actionLabels, null);
                                        if (result >= 0) {
                                            PushContent.setActionId(actionIds[result]);
                                        }
                                    } else {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, messageBody, messageBody, 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, new String[]{"OK"}, null);
                                        
                                    }
                                    if (result >= 0) {
                                        JavaSEPort.resumeApp();
                                    }
                                }
                                if (result >= 0) {
                                    push.invoke(app, messageBody);
                                }
                                
                                break;
                            case 2:
                                PushContent.setMetaData(messageBody);
                                PushContent.setType(2);
                                push.invoke(app, messageBody);
                                break;
                            case 3:
                                parts = messageBody.split(";");
                                PushContent.setMetaData(parts[1]);
                                PushContent.setBody(parts[0]);
                                PushContent.setType(3);
                                if (Display.getInstance().isMinimized()) {
                                    
                                    if (actionIds != null) {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, parts[0], parts[0], 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, actionLabels, null);
                                        if (result >= 0) {
                                            PushContent.setActionId(actionIds[result]);
                                        }
                                    } else {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, parts[0], parts[0], 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, new String[]{"OK"}, null);
                                        
                                    }
                                    if (result >= 0) {
                                        JavaSEPort.resumeApp();
                                    }
                                }
                                if (result >= 0) {
                                    Display.getInstance().setProperty("pushType", "1");
                                    push.invoke(app, parts[0]);
                                    Display.getInstance().setProperty("pushType", "2");
                                    push.invoke(app, parts[1]);
                                }
                                break;
                            case 4:
                                parts = messageBody.split(";");
                                PushContent.setTitle(parts[0]);
                                PushContent.setBody(parts[1]);
                                PushContent.setType(4);
                                if (Display.getInstance().isMinimized()) {
                                    
                                    if (actionIds != null) {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, parts[1], parts[0], 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, actionLabels, null);
                                        if (result >= 0) {
                                            PushContent.setActionId(actionIds[result]);
                                        }
                                    } else {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, parts[1], parts[0], 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, new String[]{"OK"}, null);
                                        
                                    }
                                    if (result >= 0) {
                                        JavaSEPort.resumeApp();
                                    }
                                }
                                if (result >= 0) {
                                    Display.getInstance().setProperty("pushType", "4");
                                    push.invoke(app, parts[0]+";"+parts[1]);
                                }
                                break;
                            case 5:
                                PushContent.setBody(messageBody);
                                PushContent.setType(1);
                                if (Display.getInstance().isMinimized()) {
                                    
                                    if (actionIds != null) {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, messageBody, messageBody, 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, actionLabels, null);
                                        if (result >= 0) {
                                            PushContent.setActionId(actionIds[result]);
                                        }
                                    } else {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, messageBody, messageBody, 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, new String[]{"OK"}, null);
                                        
                                    }
                                    if (result >= 0) {
                                        JavaSEPort.resumeApp();
                                    }
                                }
                                if (result >= 0) {
                                    Display.getInstance().setProperty("pushType", "1");
                                    push.invoke(app, messageBody);
                                }
                                break;
                            case 101:
                                PushContent.setBody(messageBody.substring(messageBody.indexOf(" ") + 1));
                                PushContent.setType(1);
                                if (Display.getInstance().isMinimized()) {
                                    
                                    if (actionIds != null) {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, messageBody.substring(messageBody.indexOf(" ") + 1), messageBody.substring(messageBody.indexOf(" ") + 1), 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, actionLabels, null);
                                        if (result >= 0) {
                                            PushContent.setActionId(actionIds[result]);
                                        }
                                    } else {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, messageBody.substring(messageBody.indexOf(" ") + 1), messageBody.substring(messageBody.indexOf(" ") + 1), 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, new String[]{"OK"}, null);
                                        
                                    }
                                    if (result >= 0) {
                                        JavaSEPort.resumeApp();
                                    }
                                }
                                if (result >= 0) {
                                    push.invoke(app, messageBody.substring(messageBody.indexOf(" ") + 1));
                                }
                                break;
                            case 102:
                                parts = messageBody.split(";");
                                PushContent.setTitle(parts[1]);
                                PushContent.setBody(parts[2]);
                                PushContent.setType(2);
                                
                                if (Display.getInstance().isMinimized()) {
                                    
                                    if (actionIds != null) {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, parts[2], parts[1], 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, actionLabels, null);
                                        if (result >= 0) {
                                            PushContent.setActionId(actionIds[result]);
                                        }
                                    } else {
                                        result = javax.swing.JOptionPane.showOptionDialog(null, parts[2], parts[1], 0, javax.swing.JOptionPane.INFORMATION_MESSAGE, imageIcon, new String[]{"OK"}, null);
                                        
                                    }
                                    if (result >= 0) {
                                        JavaSEPort.resumeApp();
                                    }
                                }
                                if (result >= 0) {
                                    push.invoke(app, parts[1] + ";" + parts[2]);
                                }
                                break;
                            default:
                                throw new RuntimeException("Unsupported push type: " + messageTypeByte);

                        }

                        //push.invoke(app, message);
                    } catch (Exception ex) {
                        ex.printStackTrace();
                    }
                }
            });
        }
    }

    private static void setProxySettings() {
        Preferences proxyPref = Preferences.userNodeForPackage(Component.class);
        int proxySel = proxyPref.getInt("proxySel", 2);
        String proxySelHttp = proxyPref.get("proxySel-http", "");
        String proxySelPort = proxyPref.get("proxySel-port", "");

        switch (proxySel) {
            case 1:
                System.getProperties().remove("java.net.useSystemProxies");
                System.getProperties().remove("http.proxyHost");
                System.getProperties().remove("http.proxyPort");
                System.getProperties().remove("https.proxyHost");
                System.getProperties().remove("https.proxyPort");
                break;
            case 2:
                System.setProperty("java.net.useSystemProxies", "true");
                System.getProperties().remove("http.proxyHost");
                System.getProperties().remove("http.proxyPort");
                System.getProperties().remove("https.proxyHost");
                System.getProperties().remove("https.proxyPort");
                break;
            case 3:
                System.setProperty("http.proxyHost", proxySelHttp);
                System.setProperty("http.proxyPort", proxySelPort);
                System.setProperty("https.proxyHost", proxySelHttp);
                System.setProperty("https.proxyPort", proxySelPort);
                break;
        }
    }
    
    static Object getApp() {
        return app;
    }
    
    private static java.awt.Image fitImage(java.awt.Image img, int w, int h) {
        java.awt.image.BufferedImage resizedimage = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g2 = resizedimage.createGraphics();
        g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(img, 0, 0, w, h, null);
        g2.dispose();
        return resizedimage;
    }
    
    private static void exit() {
        Display.getInstance().callSerially(new Runnable() {
            public void run() {
                // Command-Q and the Dock's Quit: an exit request listener may keep the app
                // running (unsaved changes, Cancel)
                if (!Display.getInstance().requestExit()) {
                    return;
                }
                stopApp();
                destroyApp();
                Display.getInstance().exitApplication();
            }
        });
        
    }
    
    
    private static void startSourceWatcher(File codenameOneSettingsFile, Class launcherClass) throws IOException {
        File props = codenameOneSettingsFile;
        File projectDir = props.getAbsoluteFile().getParentFile();
        sourceWatcher = new SourceChangeWatcher();
            // A Gradle launch names the source set's real directories; a
            // sourceSets block can move them off the conventional layout.
            String gradleRoots = System.getProperty(SourceChangeWatcher.SOURCE_ROOTS_PROPERTY);
            if (gradleRoots != null && gradleRoots.length() > 0) {
                for (String root : gradleRoots.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                    File dir = new File(root);
                    if (dir.exists()) {
                        sourceWatcher.addWatchFolder(dir);
                    }
                }
            } else {
                // Maven and Gradle both keep sources in src/main/{java,kotlin,rad}
                // of the project directory (common/ for Maven, the root for
                // Gradle), which props sits in either way.
                File srcMain = new File(projectDir, "src" + File.separator + "main" + File.separator + "java");
                if (srcMain.exists()) {
                    sourceWatcher.addWatchFolder(srcMain);
                }
                File srcMainKotlin = new File(projectDir, "src" + File.separator + "main" + File.separator + "kotlin");
                if (srcMainKotlin.exists()) {
                    sourceWatcher.addWatchFolder(srcMainKotlin);
                }

                File srcRad = new File(projectDir, "src" + File.separator + "main" + File.separator + "rad");
                if (srcRad.exists()) {
                    sourceWatcher.addWatchFolder(srcRad);
                }
            }
            
            File hotswapPropsFile = new File(projectDir.getParentFile(), "javase" + File.separator + "src" + File.separator + "main" + File.separator + "resources" + File.separator + "hotswap-agent.properties");
            File gradleHotswapProps = SimulatorProject.gradleHotswapProperties();
            if (gradleHotswapProps != null) {
                hotswapPropsFile = gradleHotswapProps;
            }
            
            InputStream hotswapPropsStream;
            if (hotswapPropsFile.exists()) {
                hotswapPropsStream = new FileInputStream(hotswapPropsFile);
            } else {
                hotswapPropsStream = launcherClass.getResourceAsStream("/hotswap-agent.properties");
            }
            if (hotswapPropsStream != null) {
                System.out.println("Found hotswap-agent.properties file");
                Properties hotswapProps = new Properties();
                hotswapProps.load(hotswapPropsStream);
                System.out.println("Hotswap Properties:"+hotswapProps);
                try {
                    hotswapPropsStream.close();
                } catch (Exception ex){}
                
                //String extraClasspath = new File(props.getParentFile(), "target" +File.separator + "classes").getAbsolutePath();//hotswapProps.getProperty("extraClasspath");
                String extraClasspath = hotswapProps.getProperty("extraClasspath");
                String ownClasses = SimulatorProject.classesDir(projectDir).getAbsolutePath();
                extraClasspath = extraClasspath == null ? ownClasses : ownClasses + "; " + extraClasspath;
                if (extraClasspath != null) {
                    System.out.println("extraClasspath="+extraClasspath);
                    String[] extraPaths = extraClasspath.split(";");
                    for (String extraPath : extraPaths) {
                        extraPath = extraPath.trim();
                        if (extraPath.isEmpty()) continue;
                        File extraPathFile = new File(extraPath);
                        if (!extraPathFile.exists() || sourceWatcher.hasWatchFolder(extraPathFile)) {
                            System.out.println(extraPathFile+" not found");
                            continue;
                        }
                        if (extraPathFile.getName().equals("classes")) {
                            extraPathFile = extraPathFile.getParentFile();
                        }
                        if (extraPathFile.getName().equals("target")) {
                            extraPathFile = extraPathFile.getParentFile();
                        }
                        File src = new File(extraPathFile, "src");
                        if (!src.exists()) {
                            System.out.println(src+" not found");
                            continue;
                        }
                        File main = new File(src, "main");
                        if (!main.exists()) {
                            System.out.println(main+" not found");
                            continue;
                        }
                        File java = new File(main, "java");
                        if (java.exists()) {
                            sourceWatcher.addWatchFolder(java);
                        }
                        File kotlin = new File(main, "kotlin");
                        if (kotlin.exists()) {
                            sourceWatcher.addWatchFolder(kotlin);
                        }
                    }
                }
                
                
            } else {
                System.out.println("Did not find hotswap-agent.properties file");
            }
            Thread sourceWatcherThread = new Thread(sourceWatcher);
            sourceWatcherThread.setDaemon(true);
            sourceWatcherThread.start();
    }
    
}
