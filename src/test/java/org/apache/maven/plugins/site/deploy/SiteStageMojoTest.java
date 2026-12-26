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

import java.util.Arrays;
import java.util.Collections;

import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.DistributionManagement;
import org.apache.maven.model.Site;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SiteStageMojoTest {
    private final MavenProject current = new MavenProject();
    private final MavenSession session = mock(MavenSession.class);
    private final SiteStageMojo mojo = new SiteStageMojo() {
        {
            project = current;
            mavenSession = session;
        }
    };

    @Test
    void stagesAtRootWithoutDistributionManagement() throws Exception {
        when(session.getAllProjects()).thenReturn(Collections.singletonList(current));
        assertEquals("./", mojo.getDeployModuleDirectory());
    }

    @Test
    void stagesAtRootWithoutSiteUrl() throws Exception {
        when(session.getAllProjects()).thenReturn(Collections.singletonList(current));
        DistributionManagement management = new DistributionManagement();
        management.setSite(new Site());
        current.setDistributionManagement(management);
        assertEquals("./", mojo.getDeployModuleDirectory());
    }

    @Test
    void requiresSiteEvenWhenOnlyOneModuleIsSelected() {
        when(session.getProjects()).thenReturn(Collections.singletonList(current));
        when(session.getAllProjects()).thenReturn(Arrays.asList(current, new MavenProject()));
        assertThrows(MojoExecutionException.class, mojo::getDeployModuleDirectory);
    }

    @Test
    void emptyTopSiteUrlCountsAsUnset() throws Exception {
        when(session.getAllProjects()).thenReturn(Collections.singletonList(current));
        mojo.topSiteURL = "";
        assertEquals("./", mojo.getDeployModuleDirectory());
    }

    @Test
    void explicitTopSiteUrlStillRequiresModuleUrl() {
        when(session.getAllProjects()).thenReturn(Collections.singletonList(current));
        mojo.topSiteURL = "https://example.org/";
        assertThrows(MojoExecutionException.class, mojo::getDeployModuleDirectory);
    }
}
