package org.jetbrains.kotlin.cli.jvm.config;

import org.jetbrains.kotlin.cli.common.config.ContentRoot;

import java.io.File;

/** Mirror of upstream JvmContentRoot: a content root backed by a file. */
public interface JvmContentRoot extends JvmContentRootBase, ContentRoot {
    File getFile();
}
