/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.plugins.site.deploy;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.function.Consumer;

/**
 * Copies a generated site to the local staging directory and keeps the symbolic links in it.
 */
final class LocalSiteCopy {
    private final Path site;
    private final Path root;
    private final Path destination;
    private final Consumer<String> warn;

    private LocalSiteCopy(Path site, Path root, Path destination, Consumer<String> warn) {
        this.site = site;
        this.root = root;
        this.destination = destination;
        this.warn = warn;
    }

    /**
     * Copy a site, or the part of it for one locale, to its place in the staging directory. What an earlier staging
     * left there is overwritten, whether it is a link or a copy.
     *
     * @param siteDirectory the whole generated site
     * @param source the directory to copy: <code>siteDirectory</code> or the directory of a locale in it
     * @param staging the staging directory
     * @param module the path of the module in the staging directory
     * @param warn receives a message for each link that is left out
     * @throws IOException if copying fails or <code>module</code> leads out of the staging directory
     */
    static void copy(Path siteDirectory, Path source, Path staging, String module, Consumer<String> warn)
            throws IOException {
        Path site = siteDirectory.toRealPath();
        Path root = source.toRealPath();
        Path base = staging.toRealPath();
        Path destination = base.resolve(module).normalize();
        // as existing files are replaced, the destination must not contain the site either
        if (!destination.startsWith(base) || destination.startsWith(site) || site.startsWith(destination)) {
            throw new IOException("Invalid staging destination: " + destination);
        }
        Path current = base;
        for (Path part : base.relativize(destination)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Refusing to stage through link " + current);
            }
            Files.createDirectories(current);
        }
        new LocalSiteCopy(site, root, destination, warn).copy();
    }

    private void copy() throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                directory(output(dir));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isSymbolicLink()) {
                    link(file);
                } else if (attrs.isRegularFile()) {
                    file(file, output(file));
                } else {
                    warn.accept("Skipping special file " + file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private Path output(Path file) {
        return destination.resolve(root.relativize(file).toString());
    }

    private void link(Path link) throws IOException {
        Path target = Files.readSymbolicLink(link);
        Path resolved = link.resolveSibling(target).normalize();
        if (target.isAbsolute()
                || !resolved.startsWith(site)
                || link.startsWith(resolved)
                || !Files.exists(resolved)
                || !resolved.toRealPath().equals(resolved)) {
            warn.accept("Skipping unsupported site link " + link);
        } else if (resolved.startsWith(root)) {
            Path output = output(link);
            delete(output);
            Files.createSymbolicLink(output, link.getParent().relativize(resolved));
        } else {
            // a locale is staged apart from the rest of the site, where the link would lead elsewhere
            copyTarget(resolved, output(link));
        }
    }

    private void copyTarget(Path target, Path output) throws IOException {
        Files.walkFileTree(target, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                directory(output.resolve(target.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (attrs.isRegularFile()) {
                    file(
                            file,
                            file.equals(target)
                                    ? output
                                    : output.resolve(target.relativize(file).toString()));
                } else {
                    warn.accept("Skipping unsupported site link " + file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void directory(Path dir) throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(dir);
            Files.createDirectory(dir);
        }
    }

    private static void file(Path file, Path output) throws IOException {
        if (Files.isDirectory(output, LinkOption.NOFOLLOW_LINKS)) {
            delete(output);
        }
        Files.copy(file, output, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Delete a file, a link (not its target) or a directory with its content. */
    private static void delete(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null) {
                    throw e;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
