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
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalSiteCopyTest {
    private final List<String> warnings = new ArrayList<>();

    @TempDir
    private Path temp;

    private Path site;
    private Path stage;

    @BeforeEach
    void setUp() throws IOException {
        site = Files.createDirectory(temp.resolve("site"));
        stage = Files.createDirectory(temp.resolve("stage"));
        Files.write(site.resolve("page"), new byte[] {1});
    }

    private static void link(Path link, String target) throws IOException {
        try {
            Files.createSymbolicLink(link, Paths.get(target));
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false, "Symbolic links unavailable: " + e);
        }
    }

    private void copy(Path source, String module) throws IOException {
        LocalSiteCopy.copy(site, source, stage, module, warnings::add);
    }

    @Test
    void preservesInternalLinksAndSkipsInvalidOnes() throws IOException {
        link(site.resolve("alias"), "page");
        link(site.resolve("loop"), ".");
        link(site.resolve("missing"), "absent");
        link(site.resolve("escape"), "../stage");
        link(site.resolve("absolute"), site.resolve("page").toString());

        copy(site, "child");

        assertEquals(4, warnings.size());
        assertTrue(Files.isSymbolicLink(stage.resolve("child/alias")));
        assertTrue(Files.isSameFile(stage.resolve("child/page"), stage.resolve("child/alias")));
    }

    @Test
    void replacesTheCopiesOfAnEarlierStaging() throws IOException {
        Files.createDirectory(site.resolve("v1"));
        Files.write(site.resolve("v1/index"), new byte[] {1});
        link(site.resolve("alias"), "page");
        link(site.resolve("latest"), "v1");
        Files.write(stage.resolve("alias"), new byte[] {2});
        Files.createDirectory(stage.resolve("latest"));
        Files.write(stage.resolve("latest/index"), new byte[] {2});

        copy(site, "./");
        copy(site, "./");

        assertEquals(Paths.get("page"), Files.readSymbolicLink(stage.resolve("alias")));
        assertEquals(Paths.get("v1"), Files.readSymbolicLink(stage.resolve("latest")));
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void replacesALinkThatIsNowADirectory() throws IOException {
        Files.createDirectory(site.resolve("latest"));
        Files.write(site.resolve("latest/index"), new byte[] {1});
        Path other = Files.createDirectory(temp.resolve("other"));
        link(stage.resolve("latest"), other.toString());

        copy(site, "./");

        assertFalse(Files.isSymbolicLink(stage.resolve("latest")));
        assertTrue(Files.exists(stage.resolve("latest/index")));
        // nothing is written through the old link
        assertFalse(Files.exists(other.resolve("index")));
    }

    @Test
    void copiesTheTargetOfALinkOutOfTheLocale() throws IOException {
        Files.createDirectories(site.resolve("images/icons"));
        Files.write(site.resolve("images/icons/a"), new byte[] {1});
        Path locale = Files.createDirectory(site.resolve("fr"));
        link(locale.resolve("page"), "../page");
        link(locale.resolve("images"), "../images");

        copy(locale, "fr/child");

        assertTrue(Files.isRegularFile(stage.resolve("fr/child/page"), LinkOption.NOFOLLOW_LINKS));
        assertFalse(Files.isSymbolicLink(stage.resolve("fr/child/images")));
        assertTrue(Files.exists(stage.resolve("fr/child/images/icons/a")));
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void refusesToStageThroughALinkOutOfTheStagingDirectory() throws IOException {
        Path other = Files.createDirectory(temp.resolve("other"));
        link(stage.resolve("outside"), other.toString());

        assertThrows(IOException.class, () -> copy(site, "outside"));
        assertFalse(Files.exists(other.resolve("page")));
    }

    @Test
    void rejectsOverlapAndEscapes() {
        assertThrows(IOException.class, () -> copy(site, "../other"));
        assertThrows(IOException.class, () -> LocalSiteCopy.copy(site, site, site, "./", warnings::add));
        assertThrows(IOException.class, () -> LocalSiteCopy.copy(site, site, temp, "./", warnings::add));
        assertTrue(Files.exists(site.resolve("page")));
    }
}
