package org.jetbrains.kotlin.cli.jvm.plugins;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Mirror of upstream Kotlin object ServiceLoaderLite
 * (compiler/cli/src/org/jetbrains/kotlin/cli/jvm/plugins, Apache 2.0 JetBrains).
 * Reads META-INF/services entries from the immediate roots of the given
 * URLClassLoader without java.util.ServiceLoader.
 */
public final class ServiceLoaderLite {

    public static final ServiceLoaderLite INSTANCE = new ServiceLoaderLite();

    private static final String SERVICE_DIRECTORY_LOCATION = "META-INF/services/";

    private ServiceLoaderLite() {
    }

    public <T> List<T> loadImplementations(Class<? extends T> service, URLClassLoader classLoader) {
        List<File> files = new ArrayList<File>();
        for (URL url : classLoader.getURLs()) {
            try {
                files.add(Paths.get(url.toURI()).toFile());
            } catch (FileSystemNotFoundException e) {
                throw new IllegalArgumentException("Only local URLs are supported, got " + url.getProtocol());
            } catch (UnsupportedOperationException e) {
                throw new IllegalArgumentException("Only local URLs are supported, got " + url.getProtocol());
            } catch (Exception e) {
                throw new IllegalArgumentException("Only local URLs are supported, got " + url.getProtocol());
            }
        }
        return loadImplementations(service, files, classLoader);
    }

    public <T> List<T> loadImplementations(Class<? extends T> service, List<File> files, ClassLoader classLoader) {
        List<T> implementations = new ArrayList<T>();
        for (String className : findImplementations(service, files)) {
            try {
                Object instance = Class.forName(className, false, classLoader).newInstance();
                implementations.add(service.cast(instance));
            } catch (Throwable e) {
                throw new RuntimeException("Error loading service implementation " + className, e);
            }
        }
        return implementations;
    }

    public Set<String> findImplementations(Class<?> service, List<File> files) {
        Set<String> out = new LinkedHashSet<String>();
        for (File file : files) {
            out.addAll(findImplementations(service, file));
        }
        return out;
    }

    private Set<String> findImplementations(Class<?> service, File file) {
        String classIdentifier = service.getName();
        if (file.isDirectory()) {
            return findImplementationsInDirectory(classIdentifier, file);
        }
        if (file.isFile() && file.getName().toLowerCase().endsWith(".jar")) {
            return findImplementationsInJar(classIdentifier, file);
        }
        return new LinkedHashSet<String>();
    }

    private Set<String> findImplementationsInDirectory(String classId, File file) {
        File serviceFile = new File(file, SERVICE_DIRECTORY_LOCATION + classId);
        if (!serviceFile.isFile()) {
            return new LinkedHashSet<String>();
        }
        try {
            java.io.FileReader reader = new java.io.FileReader(serviceFile);
            try {
                return parseLines(reader);
            } finally {
                reader.close();
            }
        } catch (IOException e) {
            throw new RuntimeException("Error loading services from " + file, e);
        }
    }

    private Set<String> findImplementationsInJar(String classId, File file) {
        ZipFile zipFile;
        try {
            zipFile = new ZipFile(file);
        } catch (IOException e) {
            throw new RuntimeException("Error loading services from " + file, e);
        }
        try {
            ZipEntry entry = zipFile.getEntry(SERVICE_DIRECTORY_LOCATION + classId);
            if (entry == null) {
                return new LinkedHashSet<String>();
            }
            InputStream stream = zipFile.getInputStream(entry);
            try {
                return parseLines(new InputStreamReader(stream, "UTF-8"));
            } finally {
                stream.close();
            }
        } catch (IOException e) {
            throw new RuntimeException("Error loading services from " + file, e);
        } finally {
            try {
                zipFile.close();
            } catch (IOException ignore) {
            }
        }
    }

    private Set<String> parseLines(java.io.Reader reader) throws IOException {
        Set<String> out = new LinkedHashSet<String>();
        BufferedReader buffered = new BufferedReader(reader);
        String line;
        while ((line = buffered.readLine()) != null) {
            int hash = line.indexOf('#');
            String actualLine = (hash >= 0 ? line.substring(0, hash) : line).trim();
            if (actualLine.isEmpty()) {
                continue;
            }
            out.add(actualLine);
        }
        return out;
    }
}
