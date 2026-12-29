package org.jetbrains.kotlin.cli.jvm.config;

/** Mirror of upstream JvmClasspathRootBase: adds the isSdkRoot flag. */
public interface JvmClasspathRootBase extends JvmContentRootBase {
    boolean isSdkRoot();
}
