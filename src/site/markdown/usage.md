---
title: Usage
author: 
  - Vincent Siveton
  - _vincent.siveton@gmail.com_
  - Maria Odea Ching
date: 2012-01-12
---

<!--
Licensed to the Apache Software Foundation (ASF) under one
or more contributor license agreements.  See the NOTICE file
distributed with this work for additional information
regarding copyright ownership.  The ASF licenses this file
to you under the Apache License, Version 2.0 (the
"License"); you may not use this file except in compliance
with the License.  You may obtain a copy of the License at

  http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing,
software distributed under the License is distributed on an
"AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
KIND, either express or implied.  See the License for the
specific language governing permissions and limitations
under the License.
-->

# Usage

You can put additional content (e.g. documentation, resources, etc.) in your site. See [Creating a site](https://maven.apache.org/guides/mini/guide-site.html) for more information on this. If you want to change the menus, breadcrumbs, links or logos on your pages you need to add and configure a [site descriptor](https://maven.apache.org/guides/mini/guide-site-descriptor.html). If you like, you also can let Maven generate some [reports](./examples/configuring-reports.html) for you, based on the contents of your POM.

<!-- MACRO{toc|section=1|fromDepth=2|toDepth=3} -->

## Generating a Site

To generate the project&apos;s site and reports, execute:

```shell
mvn site
```

By default, the resulting site will be in the `target/site/` directory.

**Note:** If you have a multi module project, then the links between the parent and child modules will _not_ work when you use `mvn site` or `mvn site:site`. If you want to use those links, you should use `mvn site:stage` instead. You can read more about that goal further down on this page in the section called &apos;_Staging a Site_&apos;.

**Note:** For performance reasons, the Site Plugin compares the timestamps of generated files and corresponding source documents, and only regenerates documents that have changed since the last build. However, this only applies to documentation source documents (Markdown, APT, XDoc and so on). If you change anything in your `site.xml`, any relevant sections in your POM, any relevant properties or resource files, or the `-D` properties you pass on the command line, run `mvn clean site` to make sure all references and links are correct.

### Sharing static resources

Add an execution of `site:attach-resources` to the producer; it runs in the `package` phase and attaches the content of `src/site/resources` as a ZIP file with the classifier `site-resources`. A project without that directory attaches nothing. If the producer is a parent POM, set `<inherited>false</inherited>` on the execution unless its modules should attach their own resources too. Install or deploy the producer before building the consumer.

In the consumer, configure this execution of the Maven Dependency Plugin with the producer's coordinates:

```xml
<execution>
  <id>shared-site-resources</id>
  <phase>pre-site</phase>
  <goals><goal>unpack</goal></goals>
  <configuration>
    <artifactItems>
      <artifactItem>
        <groupId>org.example</groupId>
        <artifactId>parent</artifactId>
        <version>1.0</version>
        <type>zip</type>
        <classifier>site-resources</classifier>
        <outputDirectory>${project.build.directory}/generated-site</outputDirectory>
      </artifactItem>
    </artifactItems>
  </configuration>
</execution>
```

Run `mvn site` to include the pre-site phase. A missing archive fails resolution.

## Deploying a Site

To be able to deploy the site, you must first specify where the site will be deployed. This is set in the `<distributionManagement>` element of the POM as shown below.

```xml
<project>
  ...
  <distributionManagement>
    <site>
      <id>www.mycompany.com</id>
      <url>scp://www.mycompany.com/www/docs/project/</url>
    </site>
  </distributionManagement>
  ...
</project>
```

The `<id>` element identifies the repository, so that you can attach credentials to it in your `settings.xml` file using the [`<servers>` element](/ref/current/maven-settings/settings.html#Servers) as you would for any other repository.

The `<url>` gives the location to deploy to. In the example above we copy to the host `www.mycompany.com` using the path `/www/docs/project/` over the `scp` protocol. Only `file:` URLs work out of the box; `scp` and other protocols need a Wagon provider, see [Adding a Protocol to Deploy the Site](./examples/adding-deploy-protocol.html). For a URL that starts with `scm:`, `site:deploy` logs a message and skips the deployment unless the Wagon SCM provider is available to the plugin: publish such a site with the [Maven SCM Publish Plugin](/plugins/maven-scm-publish-plugin/). How child modules inherit the site URL is described in [Inheritance of the Site Distribution Management](https://maven.apache.org/guides/mini/guide-multimodule-site.html#Inheritance_of_the_Site_Distribution_Management).

Now you can execute the [`site:deploy`](./deploy-mojo.html) goal from your project directory.

**Note:** A site must be generated first before executing `site:deploy`.

```shell
mvn site:deploy
```

If you want to generate the site _and_ deploy it in one go, you can utilize the `site-deploy` phase of the site lifecycle. To do this, just execute:

```shell
mvn site-deploy
```

## Staging a Site

To review/test the generated web site before an official deploy, you can stage the site in a specific directory. It will use the `<distributionManagement>` element or the project hierarchy to link the project and its modules.

Just execute the [`site:stage`](./stage-mojo.html) goal from your project

```shell
mvn site:stage
```

**Note:** A site must be generated first before executing `site:stage`.

A single-project build without a site URL stages directly in the staging directory unless `topSiteURL` is set. In a multi-project build, `site:stage` works out where each module goes in the staged site from the site URLs in `<distributionManagement>`, so the project, or a parent it inherits from, needs a `<site>` element with both an `<id>` and a `<url>`, even though nothing is deployed there. A project that publishes its site some other way, for example with the [Maven SCM Publish Plugin](/plugins/maven-scm-publish-plugin/), can use any URL:

```xml
<distributionManagement>
  <site>
    <id>local</id>
    <url>file:///tmp/site</url>
  </site>
</distributionManagement>
```

By default, the site will be staged in a directory `target/staging/`. A different staging location can be chosen with the `stagingDirectory` parameter as shown below:

```shell
mvn site:stage -DstagingDirectory=C:\fullsite
```

**Note:** `stagingDirectory` cannot be dynamic, i.e. `stagingDirectory=${basedir}\fullsite`

To stage a site and deploy it, execute the [`site:stage-deploy`](./stage-deploy-mojo.html) goal from your project with the required parameters. The `site:stage-deploy` goal will use the value of `distributionManagement.site.id` as default id to lookup the server section in your `settings.xml`; unless this is not defined, then the String `stagingSite` will be used as id. So if you need to add your username or password separately for stage-deploy in `settings.xml`, you should use `<id>stagingSite</id>` for that `<server>` section. See the [Guide to Deployment and Security Settings](/guides/mini/guide-deployment-security-settings.html) for more information on this.

By default, the site will be stage-deployed to `${distributionManagement.site.url}/staging/`. A different location can be chosen with the `stagingSiteURL` parameter as shown below:

```shell
mvn site:stage-deploy -DstagingSiteURL=scp://www.mycompany.com/www/project/
```

**Note:** A site must be generated first before executing `site:stage-deploy`.

## Running a Site

The Site Plugin can also be used to start up the site in a local HTTP server. To do this, execute:

```shell
mvn site:run
```

The server will, by default, be started on `http://localhost:8080/`, and renders each page when it is requested, so an edited document shows up on the next reload. It uses the HTTP server provided by the JDK. The `port` and `host` parameters change the address, for example `mvn site:run -Dport=9000`; see [Configuring Site Run](./examples/siterun.html).

**Note:** Running a site only works for single-module sites. To preview a multi-module site one should use `site:stage`.

To write the pages to `target/site` instead, run [`site:auto-refresh`](./auto-refresh-mojo.html): it renders the site once, then renders a document again whenever its source changes, until you press Enter. In batch mode (`-B`) it renders the site once and stops.

## Rebuilding a Published (Released) Site

In general, site documentation is published as part of a release. This means that changes to the documentation depend on a new release before being visible _or_ you must accept that the documentation refers to a snapshot version instead of the latest release version. To solve that problem, you first need to configure your project for reproducibility by setting the `project.build.outputTimestamp` model property. Then branch off from the SCM tag you want to modify, perform the changes, commit them and then rebuild, finally publish updated site. The underlying Maven Doxia Sitetools will automatically inject that property as `publishDate` Velocity context property into the site and the skin won&apos;t render a newer (current) date, but use this one. See the [`publishDate` IT](https://github.com/apache/maven-site-plugin/tree/master/src/it/projects/publishDate) for a configuration example.

