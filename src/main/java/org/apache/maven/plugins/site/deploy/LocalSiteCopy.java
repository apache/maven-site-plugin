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
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.function.Consumer;

final class LocalSiteCopy {
    private LocalSiteCopy() {}

    static void copy(Path source, Path staging, String module, Consumer<String> warn) throws IOException {
        Path root = source.toRealPath();
        Path base = staging.toRealPath();
        Path destination = base.resolve(module).normalize();
        if (!destination.startsWith(base) || destination.startsWith(root) || root.startsWith(destination)) {
            throw new IOException("Invalid staging destination: " + destination);
        }
        directory(base, destination);
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                directory(destination, destination.resolve(root.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path output = destination.resolve(root.relativize(file));
                if (attrs.isSymbolicLink()) {
                    Path target = Files.readSymbolicLink(file);
                    Path resolved = file.resolveSibling(target).normalize();
                    if (target.isAbsolute()
                            || !resolved.startsWith(root)
                            || file.startsWith(resolved)
                            || !Files.exists(resolved)
                            || !resolved.toRealPath().equals(resolved)) {
                        warn.accept("Skipping unsupported site link " + file);
                        return FileVisitResult.CONTINUE;
                    }
                    Path relative = file.getParent().relativize(resolved);
                    if (Files.isSymbolicLink(output)) {
                        Files.delete(output);
                    }
                    Files.createSymbolicLink(output, relative);
                } else if (attrs.isRegularFile()) {
                    Files.copy(file, output, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    warn.accept("Skipping special file " + file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void directory(Path base, Path dir) throws IOException {
        Path current = base;
        for (Path part : base.relativize(dir)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) {
                throw new IOException("Refusing to stage through link " + current);
            }
            Files.createDirectories(current);
        }
    }
}
