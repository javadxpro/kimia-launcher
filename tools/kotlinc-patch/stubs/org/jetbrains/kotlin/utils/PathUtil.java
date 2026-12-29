package org.jetbrains.kotlin.utils;

import java.io.File;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashSet;

import kotlin.sequences.Sequence;

/**
 * Mirror of upstream Kotlin object PathUtil (compiler/util, Apache 2.0 JetBrains).
 * The Android-oriented embeddable artifact ships KotlinPaths and
 * KotlinPathsFromHomeDir but not PathUtil (its upstream implementation depends
 * on org.jetbrains.jps.model.java.impl.JavaSdkUtil, which is absent), so this
 * Java re-implementation provides the same surface:
 *
 *   object PathUtil { INSTANCE; getKotlinPathsForCompiler();
 *     getKotlinPathsForDistDirectory(); getKOTLIN_SCRIPTING_PLUGIN_CLASSPATH_JARS();
 *     getResourcePathForClass(Class); getJdkClassesRootsFromCurrentJre() }
 */
public final class PathUtil implements KotlinPaths {

    public static final PathUtil INSTANCE = new PathUtil();

    private static final File NO_PATH = new File("<no_path>");

    private final File libPath;
    private final File homePath;

    private PathUtil() {
        File jarFile = locateJarOfClass(PathUtil.class);
        if (jarFile != null) {
            libPath = jarFile.getParentFile();
            homePath = libPath.getParentFile() != null ? libPath.getParentFile() : libPath;
        } else {
            libPath = new File(System.getProperty("kotlin.home", "."), "lib");
            homePath = new File(System.getProperty("kotlin.home", "."));
        }
    }

    /** Upstream KOTLIN_SCRIPTING_PLUGIN_CLASSPATH_JARS (object val; static field + instance getter). */
    public static final String[] KOTLIN_SCRIPTING_PLUGIN_CLASSPATH_JARS = {
            "kotlin-scripting-compiler-plugin.jar",
            "kotlin-scripting-compiler-impl.jar",
            "kotlinx-coroutines-core-jvm.jar",
            "kotlin-scripting-common.jar",
            "kotlin-scripting-jvm.jar",
            "kotlin-scripting-js.jar",
            "js.engines.jar",
    };

    public String[] getKOTLIN_SCRIPTING_PLUGIN_CLASSPATH_JARS() {
        return KOTLIN_SCRIPTING_PLUGIN_CLASSPATH_JARS;
    }

    /** @JvmStatic upstream: called statically by the compiler. */
    public static KotlinPaths getKotlinPathsForCompiler() {
        return INSTANCE;
    }

    /** @JvmStatic upstream: called statically by the compiler. */
    public static KotlinPaths getKotlinPathsForDistDirectory() {
        return INSTANCE;
    }

    /** @JvmStatic upstream. */
    public static File getResourcePathForClass(Class<?> aClass) {
        return locateJarOfClass(aClass);
    }

    private static File locateJarOfClass(Class<?> aClass) {
        try {
            java.security.ProtectionDomain domain = aClass.getProtectionDomain();
            java.security.CodeSource source = domain.getCodeSource();
            if (source == null) {
                return null;
            }
            java.net.URL location = source.getLocation();
            if (location == null) {
                return null;
            }
            File file;
            try {
                file = new File(location.toURI());
            } catch (URISyntaxException e) {
                file = new File(location.getPath());
            }
            if (file.isFile()) {
                return file.getAbsoluteFile();
            }
            return file.isDirectory() ? file.getAbsoluteFile() : null;
        } catch (Throwable ignore) {
            return null;
        }
    }

    public static List<File> getJdkClassesRootsFromCurrentJre() {
        return getJdkClassesRootsFromJre(System.getProperty("java.home"));
    }


    public static List<File> getJdkClassesRootsFromJre(String javaHome) {
        return getJdkClassesRoots(new File(javaHome));
    }

    public static List<File> getJdkClassesRoots(File jdkHome) {
        List<File> out = new ArrayList<File>();
        if (jdkHome.isDirectory()) {
            // JDK 9+: only jrt-fs.jar is usable as a plain classpath root.
            File jrtFs = new File(jdkHome, "lib/jrt-fs.jar");
            if (jrtFs.isFile()) {
                out.add(jrtFs);
            }
            // Legacy layout.
            File rt = new File(jdkHome, "jre/lib/rt.jar");
            if (rt.isFile()) {
                out.add(rt);
            }
            File rtTop = new File(jdkHome, "lib/rt.jar");
            if (rtTop.isFile()) {
                out.add(rtTop);
            }
        }
        return out;
    }

    // ---- KotlinPaths implementation (all members are abstract upstream) ----

    @Override
    public File getHomePath() {
        return homePath;
    }

    @Override
    public File getLibPath() {
        return libPath;
    }

    @Override
    public File jar(KotlinPaths.Jar jar) {
        File exact = new File(libPath, jar.getBaseName() + ".jar");
        if (exact.isFile()) {
            return exact;
        }
        // Fall back to a versioned artifact (kotlin-stdlib-1.8.10.jar etc.).
        File[] candidates = libPath.listFiles();
        if (candidates != null) {
            String prefix = jar.getBaseName() + "-";
            for (File candidate : candidates) {
                String name = candidate.getName();
                if (name.startsWith(prefix) && name.endsWith(".jar")) {
                    return candidate;
                }
            }
        }
        return exact;
    }

    @Override
    public File sourcesJar(KotlinPaths.Jar jar) {
        File exact = new File(libPath, jar.getBaseName() + "-sources.jar");
        return exact.isFile() ? exact : null;
    }

    @Override
    public List<File> classPath(Sequence<? extends KotlinPaths.Jar> jars) {
        List<File> out = new ArrayList<File>();
        java.util.Iterator<? extends KotlinPaths.Jar> it = jars.iterator();
        while (it.hasNext()) {
            out.add(jar(it.next()));
        }
        return out;
    }

    @Override
    public List<File> classPath(KotlinPaths.ClassPaths base, KotlinPaths.Jar... additionalJars) {
        Set<KotlinPaths.Jar> all = new LinkedHashSet<KotlinPaths.Jar>(base.getContents());
        all.addAll(Arrays.asList(additionalJars));
        return classPathSequence(all);
    }

    @Override
    public List<File> classPath(KotlinPaths.Jar... jars) {
        return classPathSequence(new LinkedHashSet<KotlinPaths.Jar>(Arrays.asList(jars)));
    }

    private List<File> classPathSequence(Set<KotlinPaths.Jar> jars) {
        List<File> out = new ArrayList<File>();
        for (KotlinPaths.Jar jar : jars) {
            out.add(jar(jar));
        }
        return out;
    }

    @Override
    public File getStdlibPath() {
        return jar(KotlinPaths.Jar.StdLib);
    }

    @Override
    public File getReflectPath() {
        return jar(KotlinPaths.Jar.Reflect);
    }

    @Override
    public File getScriptRuntimePath() {
        return jar(KotlinPaths.Jar.ScriptRuntime);
    }

    @Override
    public File getKotlinTestPath() {
        return jar(KotlinPaths.Jar.KotlinTest);
    }

    @Override
    public File getStdlibSourcesPath() {
        return sourcesJar(KotlinPaths.Jar.StdLib);
    }

    @Override
    public File getJsStdLibJarPath() {
        return jar(KotlinPaths.Jar.JsStdLib);
    }

    @Override
    public File getJsStdLibSrcJarPath() {
        return sourcesJar(KotlinPaths.Jar.JsStdLib);
    }

    @Override
    public File getJsKotlinTestJarPath() {
        return jar(KotlinPaths.Jar.JsKotlinTest);
    }

    @Override
    public File getAllOpenPluginJarPath() {
        return jar(KotlinPaths.Jar.AllOpenPlugin);
    }

    @Override
    public File getNoArgPluginJarPath() {
        return jar(KotlinPaths.Jar.NoArgPlugin);
    }

    @Override
    public File getLombokPluginJarPath() {
        return jar(KotlinPaths.Jar.LombokPlugin);
    }

    @Override
    public File getSamWithReceiverJarPath() {
        return jar(KotlinPaths.Jar.SamWithReceiver);
    }

    @Override
    public File getTrove4jJarPath() {
        return jar(KotlinPaths.Jar.Trove4j);
    }

    @Override
    public List<File> getCompilerClasspath() {
        return classPath(KotlinPaths.ClassPaths.Compiler);
    }

    @Override
    public File getCompilerPath() {
        return jar(KotlinPaths.Jar.Compiler);
    }
}
