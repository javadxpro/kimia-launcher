package org.jetbrains.kotlin.cli.jvm.config;

import java.io.File;

/** Mirror of upstream data class JvmModulePathRoot(file: File). */
public class JvmModulePathRoot implements JvmContentRoot {
    private final File file;

    public JvmModulePathRoot(File file) {
        this.file = file;
    }

    @Override
    public File getFile() {
        return file;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof JvmModulePathRoot && ((JvmModulePathRoot) o).file.equals(file);
    }

    @Override
    public int hashCode() {
        return file.hashCode();
    }

    @Override
    public String toString() {
        return "JvmModulePathRoot(file=" + file + ")";
    }
}
