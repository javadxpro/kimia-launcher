package org.jetbrains.kotlin.cli.jvm.config;

import org.jetbrains.kotlin.com.intellij.openapi.vfs.VirtualFile;

/** Mirror of upstream data class VirtualJvmClasspathRoot(file: VirtualFile, isSdkRoot: Boolean). */
public class VirtualJvmClasspathRoot implements JvmClasspathRootBase {
    private final VirtualFile file;
    private final boolean isSdkRoot;

    public VirtualJvmClasspathRoot(VirtualFile file) {
        this(file, false);
    }

    public VirtualJvmClasspathRoot(VirtualFile file, boolean isSdkRoot) {
        this.file = file;
        this.isSdkRoot = isSdkRoot;
    }

    public VirtualFile getFile() {
        return file;
    }

    @Override
    public boolean isSdkRoot() {
        return isSdkRoot;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof VirtualJvmClasspathRoot
                && ((VirtualJvmClasspathRoot) o).file.equals(file)
                && ((VirtualJvmClasspathRoot) o).isSdkRoot == isSdkRoot;
    }

    @Override
    public int hashCode() {
        return file.hashCode() * 31 + (isSdkRoot ? 1 : 0);
    }

    @Override
    public String toString() {
        return "VirtualJvmClasspathRoot(file=" + file + ", isSdkRoot=" + isSdkRoot + ")";
    }
}
