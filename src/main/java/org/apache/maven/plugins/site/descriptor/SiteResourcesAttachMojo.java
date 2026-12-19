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
package org.apache.maven.plugins.site.descriptor;

import javax.inject.Inject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;
import org.codehaus.plexus.archiver.ArchiverException;
import org.codehaus.plexus.archiver.zip.ZipArchiver;

import static org.codehaus.plexus.archiver.util.DefaultFileSet.fileSet;

/**
 * Attach the site's static resources as a ZIP with classifier <code>site-resources</code>.
 * Consumers can unpack the archive into their generated site directory before rendering.
 *
 * @since 3.23.0
 */
@Mojo(name = "attach-resources", defaultPhase = LifecyclePhase.PACKAGE, threadSafe = true)
public class SiteResourcesAttachMojo extends AbstractMojo {
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${basedir}/src/site")
    private File siteDirectory;

    @Parameter(defaultValue = "${project.build.directory}", required = true)
    private File archiveDirectory;

    private final MavenProjectHelper helper;
    private final ZipArchiver archiver;

    @Inject
    public SiteResourcesAttachMojo(MavenProjectHelper helper, ZipArchiver archiver) {
        this.helper = helper;
        this.archiver = archiver;
    }

    @Override
    public void execute() throws MojoExecutionException {
        File resources = new File(siteDirectory, "resources");
        if (!resources.isDirectory()) {
            throw new MojoExecutionException("Missing site resources directory: " + resources);
        }
        File archive = new File(archiveDirectory, project.getBuild().getFinalName() + "-site-resources.zip");
        try {
            Files.createDirectories(archiveDirectory.toPath());
            archiver.setDestFile(archive);
            archiver.addFileSet(fileSet(resources).prefixed("resources/"));
            archiver.createArchive();
        } catch (IOException | ArchiverException e) {
            throw new MojoExecutionException("Cannot archive site resources from " + resources, e);
        }
        helper.attachArtifact(project, "zip", "site-resources", archive);
    }
}
