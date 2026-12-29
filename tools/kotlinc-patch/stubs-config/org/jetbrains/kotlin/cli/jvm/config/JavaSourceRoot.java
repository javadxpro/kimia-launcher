package org.jetbrains.kotlin.cli.jvm.config;

import java.io.File;

/** Mirror of upstream data class JavaSourceRoot(file: File, packagePrefix: String?). */
public class JavaSourceRoot implements JvmContentRoot {
    private final File file;
    private final String packagePrefix;

    public JavaSourceRoot(File file, String packagePrefix) {
        this.file = file;
        this.packagePrefix = packagePrefix;
    }

    @Override
    public File getFile() {
        return file;
    }

    public String getPackagePrefix() {
        return packagePrefix;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof JavaSourceRoot)) return false;
        JavaSourceRoot other = (JavaSourceRoot) o;
        return file.equals(other.file) && java.util.Objects.equals(packagePrefix, other.packagePrefix);
    }

    @Override
    public int hashCode() {
        return file.hashCode() * 31 + java.util.Objects.hashCode(packagePrefix);
    }

    @Override
    public String toString() {
        return "JavaSourceRoot(file=" + file + ", packagePrefix=" + packagePrefix + ")";
    }
}
