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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalSiteCopyTest {
    @Test
    void preservesInternalLinksAndSkipsInvalidOnes(@TempDir Path temp) throws IOException {
        Path site = Files.createDirectory(temp.resolve("site"));
        Path stage = Files.createDirectory(temp.resolve("stage"));
        Files.write(site.resolve("page"), new byte[] {1});
        try {
            Files.createSymbolicLink(site.resolve("alias"), Paths.get("page"));
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false, "Symbolic links unavailable: " + e);
        }
        Files.createSymbolicLink(site.resolve("loop"), Paths.get("."));
        Files.createSymbolicLink(site.resolve("missing"), Paths.get("absent"));
        Files.createSymbolicLink(site.resolve("escape"), Paths.get("../stage"));
        Files.createSymbolicLink(site.resolve("absolute"), site.resolve("page"));
        List<String> warnings = new ArrayList<>();
        LocalSiteCopy.copy(site, stage, "child", warnings::add);
        assertEquals(4, warnings.size());
        assertTrue(Files.isSymbolicLink(stage.resolve("child/alias")));
        assertTrue(Files.isSameFile(stage.resolve("child/page"), stage.resolve("child/alias")));
        Files.createSymbolicLink(stage.resolve("outside"), site);
        assertThrows(IOException.class, () -> LocalSiteCopy.copy(site, stage, "outside", warnings::add));
    }

    @Test
    void rejectsOverlapAndEscapes(@TempDir Path temp) throws IOException {
        Path site = Files.createDirectory(temp.resolve("site"));
        Path stage = Files.createDirectory(temp.resolve("stage"));
        List<String> warnings = new ArrayList<>();
        assertThrows(IOException.class, () -> LocalSiteCopy.copy(site, stage, "../other", warnings::add));
        assertThrows(IOException.class, () -> LocalSiteCopy.copy(site, site, "./", warnings::add));
    }
}
