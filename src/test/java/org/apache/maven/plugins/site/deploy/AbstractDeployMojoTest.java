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

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.maven.model.DistributionManagement;
import org.apache.maven.model.Site;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for AbstractDeployMojo.
 */
public class AbstractDeployMojoTest {

    /**
     * Test that getTopLevelProject correctly handles SCM URLs with different repositories.
     * This is the test case for MSITE-1033.
     */
    @Test
    public void testGetTopLevelProjectWithDifferentScmUrls() throws Exception {
        // Create a mock deploy mojo
        TestDeployMojo mojo = new TestDeployMojo();

        // Create child project with SCM URL
        MavenProject childProject =
                createProjectWithSite("child", "scm:git:git@github.com:codehaus-plexus/plexus-sec-dispatcher.git/");

        // Create parent project with different SCM URL
        MavenProject parentProject =
                createProjectWithSite("parent", "scm:git:https://github.com/codehaus-plexus/plexus-pom.git/");

        // Set up the parent-child relationship
        childProject.setParent(parentProject);

        // Call getTopLevelProject - it should return childProject, not parentProject
        // because the SCM URLs point to different repositories
        MavenProject topProject = mojo.getTopLevelProject(childProject);

        // The top project should be the child project itself since the parent has a different site
        assertEquals(childProject, topProject, "Top project should be child project due to different SCM URLs");
    }

    /**
     * Test that getTopLevelProject correctly handles SCM URLs with the same repository.
     */
    @Test
    public void testGetTopLevelProjectWithSameScmUrls() throws Exception {
        // Create a mock deploy mojo
        TestDeployMojo mojo = new TestDeployMojo();

        // Create child project with SCM URL
        MavenProject childProject =
                createProjectWithSite("child", "scm:git:https://github.com/codehaus-plexus/plexus-pom.git/child");

        // Create parent project with same base SCM URL
        MavenProject parentProject =
                createProjectWithSite("parent", "scm:git:https://github.com/codehaus-plexus/plexus-pom.git/");

        // Set up the parent-child relationship
        childProject.setParent(parentProject);

        // Call getTopLevelProject - it should return parentProject
        // because the SCM URLs point to the same repository
        MavenProject topProject = mojo.getTopLevelProject(childProject);

        // The top project should be the parent project since they share the same site
        assertEquals(parentProject, topProject, "Top project should be parent project due to same SCM base URL");
    }

    /**
     * Test that getTopLevelProject correctly handles non-SCM URLs.
     */
    @Test
    public void testGetTopLevelProjectWithNonScmUrls() throws Exception {
        // Create a mock deploy mojo
        TestDeployMojo mojo = new TestDeployMojo();

        // Create child project with regular URL
        MavenProject childProject = createProjectWithSite("child", "https://example.com/site/child");

        // Create parent project with same base URL
        MavenProject parentProject = createProjectWithSite("parent", "https://example.com/site/");

        // Set up the parent-child relationship
        childProject.setParent(parentProject);

        // Call getTopLevelProject - it should return parentProject
        MavenProject topProject = mojo.getTopLevelProject(childProject);

        // The top project should be the parent project since they share the same site
        assertEquals(parentProject, topProject, "Top project should be parent project for regular URLs");
    }

    /**
     * Test that getTopLevelProject correctly handles SCM URLs with standard https format.
     */
    @Test
    public void testGetTopLevelProjectWithHttpsScmUrls() throws Exception {
        // Create a mock deploy mojo
        TestDeployMojo mojo = new TestDeployMojo();

        // Create child project with https SCM URL
        MavenProject childProject = createProjectWithSite("child", "scm:git:https://github.com/user/repo1.git/");

        // Create parent project with different https SCM URL (different domain)
        MavenProject parentProject = createProjectWithSite("parent", "scm:git:https://gitlab.com/user/repo2.git/");

        // Set up the parent-child relationship
        childProject.setParent(parentProject);

        // Call getTopLevelProject - it should return childProject
        // because the SCM URLs point to different repositories
        MavenProject topProject = mojo.getTopLevelProject(childProject);

        // The top project should be the child project itself since the parent has a different site
        assertEquals(childProject, topProject, "Top project should be child project due to different https SCM URLs");
    }

    /**
     * The reported case: sibling repositories on the same host. plexus-xml inherits from plexus-pom,
     * they share github.com, and their sites are unrelated.
     */
    @Test
    public void testGetTopLevelProjectWithSiblingRepositoriesOnSameHost() throws Exception {
        TestDeployMojo mojo = new TestDeployMojo();

        MavenProject childProject =
                createProjectWithSite("child", "scm:git:https://github.com/codehaus-plexus/plexus-xml.git");
        MavenProject parentProject =
                createProjectWithSite("parent", "scm:git:https://github.com/codehaus-plexus/plexus-pom.git");

        childProject.setParent(parentProject);

        MavenProject topProject = mojo.getTopLevelProject(childProject);

        assertEquals(childProject, topProject, "Sibling repositories do not share a site");
    }

    /**
     * Test that extractComparableUrl properly handles SVN URLs with different schemes but same host.
     * For SVN (hierarchical VCS), URLs with different schemes (http vs https) should be normalized
     * to the same scheme to allow site inheritance to recognize them as the same site.
     */
    @Test
    public void testExtractComparableUrlForSvnUrls() throws Exception {
        // Extract and normalize both URLs
        String url1 = AbstractDeployMojo.extractComparableUrl("scm:svn:http://svn.apache.org/repos/asf/maven/website");
        String url2 = AbstractDeployMojo.extractComparableUrl(
                "scm:svn:https://svn.apache.org/repos/asf/maven/website/components");

        // Both should be normalized to http scheme
        assertEquals("http://svn.apache.org/repos/asf/maven/website", url1);
        assertEquals("http://svn.apache.org/repos/asf/maven/website/components", url2);

        // Now verify they would be considered the same site by creating projects with these URLs
        TestDeployMojo mojo = new TestDeployMojo();
        MavenProject childProject =
                createProjectWithSite("child", "scm:svn:https://svn.apache.org/repos/asf/maven/website/components");
        MavenProject parentProject =
                createProjectWithSite("parent", "scm:svn:http://svn.apache.org/repos/asf/maven/website");
        childProject.setParent(parentProject);

        // The parent should be returned as the top project since they share the same SVN site
        MavenProject topProject = mojo.getTopLevelProject(childProject);
        assertEquals(
                parentProject,
                topProject,
                "Top project should be parent due to normalized SVN URLs pointing to same site");
    }

    @Test
    public void testExtractComparableUrlWithBracketedIpv6() {
        String url = AbstractDeployMojo.extractComparableUrl("scm:git:git@[2001:db8::1]:user/repo.git");
        assertEquals("ssh://[2001:db8::1]/user/repo.git", url);
    }

    @Test
    public void testExtractComparableUrlWithMalformedScmUrl() {
        String malformedUrl = "scm:invalid";
        String result = AbstractDeployMojo.extractComparableUrl(malformedUrl);
        assertEquals(malformedUrl, result);
    }

    @Test
    public void testGetTopLevelProjectWithDifferentPorts() throws Exception {
        TestDeployMojo mojo = new TestDeployMojo();
        MavenProject childProject =
                createProjectWithSite("child", "scm:git:https://example.com:8443/org/repo.git/child");
        MavenProject parentProject = createProjectWithSite("parent", "scm:git:https://example.com:9443/org/repo.git/");
        childProject.setParent(parentProject);

        MavenProject topProject = mojo.getTopLevelProject(childProject);
        assertEquals(childProject, topProject, "Projects with different ports should not share a site");
    }

    /**
     * MSITE-948: a parent with child.site.url.inherit.append.path="false" is not the top site of a child whose
     * site url lies elsewhere on the same host.
     */
    @Test
    public void testGetTopLevelProjectParentWithoutAppendPath() throws Exception {
        TestDeployMojo mojo = new TestDeployMojo();
        MavenProject childProject = createProjectWithSite("child", "https://example.org/site/child");
        MavenProject parentProject = createProjectWithSite("parent", "https://example.org/site/base-parent");
        getSite(parentProject).setChildSiteUrlInheritAppendPath(false);
        childProject.setParent(parentProject);

        assertEquals(childProject, mojo.getTopLevelProject(childProject));
    }

    @Test
    public void testGetTopLevelProjectWithAppendPathStillGroupsSiblings() throws Exception {
        TestDeployMojo mojo = new TestDeployMojo();
        MavenProject childProject = createProjectWithSite("child", "https://example.org/site/child");
        MavenProject parentProject = createProjectWithSite("parent", "https://example.org/site/base-parent");
        childProject.setParent(parentProject);

        assertEquals(parentProject, mojo.getTopLevelProject(childProject));
    }

    @Test
    public void testGetTopLevelProjectWithoutAppendPathKeepsInheritedAndNestedUrls() throws Exception {
        TestDeployMojo mojo = new TestDeployMojo();
        MavenProject parentProject = createProjectWithSite("parent", "https://example.org/site/base-parent");
        getSite(parentProject).setChildSiteUrlInheritAppendPath(false);

        MavenProject inheritedUrl = createProjectWithSite("inherited", "https://example.org/site/base-parent");
        inheritedUrl.setParent(parentProject);
        assertEquals(parentProject, mojo.getTopLevelProject(inheritedUrl));

        MavenProject nestedUrl = createProjectWithSite("nested", "https://example.org/site/base-parent/nested");
        nestedUrl.setParent(parentProject);
        assertEquals(parentProject, mojo.getTopLevelProject(nestedUrl));
    }

    private static final String SCM_URL = "scm:git:https://github.com/example/example.git";

    /**
     * MSITE-874: without a Wagon for the scm protocol, site:deploy skips an scm site URL instead of failing.
     */
    @Test
    public void testExecuteSkipsDeployWithScmSiteUrl() {
        TestDeployMojo mojo = new TestDeployMojo(true, SCM_URL);
        List<String> infos = captureInfo(mojo);

        assertDoesNotThrow(mojo::execute);

        assertTrue(
                infos.stream().anyMatch(m -> m.contains(SCM_URL) && m.contains("maven-scm-publish-plugin")),
                "The skip message names the URL and the scm publish plugin: " + infos);
    }

    /**
     * A goal that does not opt in, such as site:stage-deploy, goes on to deploy and fails as before.
     */
    @Test
    public void testExecuteDoesNotSkipScmSiteUrlUnlessGoalOptsIn() {
        TestDeployMojo mojo = new TestDeployMojo(false, SCM_URL);
        List<String> infos = captureInfo(mojo);

        // the deployment starts and fails on the input directory this test does not set
        assertThrows(NullPointerException.class, mojo::execute);

        assertTrue(infos.stream().noneMatch(m -> m.contains("Skipping site deployment")), infos.toString());
    }

    /**
     * With a Wagon registered for the scm protocol the deployment goes ahead as before.
     */
    @Test
    public void testExecuteDeploysToScmSiteUrlWithScmWagon() throws Exception {
        TestDeployMojo mojo = new TestDeployMojo(true, SCM_URL);
        Field wagons = AbstractDeployMojo.class.getDeclaredField("wagons");
        wagons.setAccessible(true);
        wagons.set(mojo, Collections.singletonMap("scm", null));
        List<String> infos = captureInfo(mojo);

        // the deployment starts and fails on the input directory this test does not set
        assertThrows(NullPointerException.class, mojo::execute);

        assertTrue(infos.stream().noneMatch(m -> m.contains("Skipping site deployment")), infos.toString());
    }

    private static List<String> captureInfo(AbstractDeployMojo mojo) {
        List<String> infos = new ArrayList<>();
        mojo.setLog(new SystemStreamLog() {
            @Override
            public void info(CharSequence content) {
                infos.add(content.toString());
            }
        });
        return infos;
    }

    private static Site getSite(MavenProject project) {
        return project.getDistributionManagement().getSite();
    }

    private MavenProject createProjectWithSite(String artifactId, String siteUrl) {
        MavenProject project = new MavenProject();
        project.setGroupId("org.apache.maven.test");
        project.setArtifactId(artifactId);
        project.setVersion("1.0");
        project.setName(artifactId);

        DistributionManagement distributionManagement = new DistributionManagement();
        Site site = new Site();
        site.setId("test-site");
        site.setUrl(siteUrl);
        distributionManagement.setSite(site);
        project.setDistributionManagement(distributionManagement);

        return project;
    }

    /**
     * Test implementation of AbstractDeployMojo for testing.
     */
    private static class TestDeployMojo extends AbstractDeployMojo {
        private final boolean skipScmUrl;

        private final String siteUrl;

        TestDeployMojo() {
            this(true, "test");
        }

        TestDeployMojo(boolean skipScmUrl, String siteUrl) {
            this.skipScmUrl = skipScmUrl;
            this.siteUrl = siteUrl;
        }

        @Override
        protected boolean isDeploy() {
            return true;
        }

        @Override
        protected boolean skipScmUrlWithoutWagon() {
            return skipScmUrl;
        }

        @Override
        protected String determineTopDistributionManagementSiteUrl() throws MojoExecutionException {
            return "test";
        }

        @Override
        protected Site determineDeploySite() throws MojoExecutionException {
            Site site = new Site();
            site.setId("test");
            site.setUrl(siteUrl);
            return site;
        }
    }
}
