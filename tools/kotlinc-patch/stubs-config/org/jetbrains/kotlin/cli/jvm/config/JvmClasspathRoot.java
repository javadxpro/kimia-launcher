package org.jetbrains.kotlin.cli.jvm.config;

import java.io.File;

/** Mirror of upstream data class JvmClasspathRoot(file: File, isSdkRoot: Boolean). */
public class JvmClasspathRoot implements JvmContentRoot, JvmClasspathRootBase {
    private final File file;
    private final boolean isSdkRoot;

    public JvmClasspathRoot(File file) {
        this(file, false);
    }

    public JvmClasspathRoot(File file, boolean isSdkRoot) {
        this.file = file;
        this.isSdkRoot = isSdkRoot;
    }

    @Override
    public File getFile() {
        return file;
    }

    @Override
    public boolean isSdkRoot() {
        return isSdkRoot;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof JvmClasspathRoot)) return false;
        JvmClasspathRoot other = (JvmClasspathRoot) o;
        return isSdkRoot == other.isSdkRoot && file.equals(other.file);
    }

    @Override
    public int hashCode() {
        return file.hashCode() * 31 + (isSdkRoot ? 1 : 0);
    }

    @Override
    public String toString() {
        return "JvmClasspathRoot(file=" + file + ", isSdkRoot=" + isSdkRoot + ")";
    }
}
