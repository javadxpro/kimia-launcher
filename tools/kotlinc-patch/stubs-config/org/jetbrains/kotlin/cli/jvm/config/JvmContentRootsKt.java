package org.jetbrains.kotlin.cli.jvm.config;

import org.jetbrains.kotlin.cli.common.CLIConfigurationKeys;
import org.jetbrains.kotlin.config.CompilerConfiguration;
import org.jetbrains.kotlin.config.CompilerConfigurationKey;
import org.jetbrains.kotlin.utils.PathUtil;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Java mirror of the upstream Kotlin 1.7.20-Beta top-level functions in
 * cli.jvm.config.JvmContentRoots.kt (Apache 2.0, JetBrains s.r.o.).
 */
public final class JvmContentRootsKt {
    @SuppressWarnings("unchecked")
    private static CompilerConfigurationKey<List<Object>> contentRootsKey() {
        try {
            Class<?> keys = Class.forName("org.jetbrains.kotlin.cli.common.CLIConfigurationKeys");
            return (CompilerConfigurationKey<List<Object>>) keys.getField("CONTENT_ROOTS").get(null);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to resolve CLIConfigurationKeys.CONTENT_ROOTS", e);
        }
    }

    private static void addRoot(CompilerConfiguration cfg, Object root) {
        cfg.add(contentRootsKey(), root);
    }

    private static List<Object> getRoots(CompilerConfiguration cfg) {
        List<Object> roots = cfg.getList(contentRootsKey());
        return roots != null ? roots : new ArrayList<Object>();
    }

    public static void addJvmClasspathRoot(CompilerConfiguration configuration, File file) {
        addRoot(configuration, new JvmClasspathRoot(file));
    }

    public static void addJvmClasspathRoots(CompilerConfiguration configuration, List<File> files) {
        for (File file : files) {
            addJvmClasspathRoot(configuration, file);
        }
    }

    public static void addJvmSdkRoots(CompilerConfiguration configuration, List<File> files) {
        for (File file : files) {
            addRoot(configuration, new JvmClasspathRoot(file, true));
        }
    }

    public static void configureJdkClasspathRoots(CompilerConfiguration configuration) {
        for (File root : PathUtil.INSTANCE.getJdkClassesRootsFromCurrentJre()) {
            addRoot(configuration, new JvmClasspathRoot(root, true));
        }
    }

    public static List<File> getJvmClasspathRoots(CompilerConfiguration configuration) {
        List<File> out = new ArrayList<File>();
        for (Object root : getRoots(configuration)) {
            if (root instanceof JvmClasspathRoot) {
                out.add(((JvmClasspathRoot) root).getFile());
            }
        }
        return out;
    }

    public static List<File> getJvmModularRoots(CompilerConfiguration configuration) {
        List<File> out = new ArrayList<File>();
        for (Object root : getRoots(configuration)) {
            if (root instanceof JvmModulePathRoot) {
                out.add(((JvmModulePathRoot) root).getFile());
            }
        }
        return out;
    }

    public static Set<File> getJavaSourceRoots(CompilerConfiguration configuration) {
        Set<File> out = new HashSet<File>();
        for (Object root : getRoots(configuration)) {
            if (root instanceof JavaSourceRoot) {
                out.add(((JavaSourceRoot) root).getFile());
            }
        }
        return out;
    }

    public static void addJavaSourceRoot(CompilerConfiguration configuration, File file, String packagePrefix) {
        addRoot(configuration, new JavaSourceRoot(file, packagePrefix));
    }

    public static void addJavaSourceRoot(CompilerConfiguration configuration, File file) {
        addJavaSourceRoot(configuration, file, null);
    }

    public static void addJavaSourceRoot$default(CompilerConfiguration configuration, File file,
                                                 String packagePrefix, int mask, Object marker) {
        if ((mask & 1) != 0) {
            packagePrefix = null;
        }
        addJavaSourceRoot(configuration, file, packagePrefix);
    }

    public static void addJavaSourceRoots(CompilerConfiguration configuration, List<File> files, String packagePrefix) {
        for (File file : files) {
            addJavaSourceRoot(configuration, file, packagePrefix);
        }
    }

    public static void addJavaSourceRoots(CompilerConfiguration configuration, List<File> files) {
        addJavaSourceRoots(configuration, files, null);
    }

    public static void addJavaSourceRoots$default(CompilerConfiguration configuration, List<File> files,
                                                  String packagePrefix, int mask, Object marker) {
        if ((mask & 1) != 0) {
            packagePrefix = null;
        }
        addJavaSourceRoots(configuration, files, packagePrefix);
    }
}
