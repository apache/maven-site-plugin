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

import javax.inject.Inject;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.apache.maven.doxia.site.inheritance.URIPathDescriptor;
import org.apache.maven.doxia.tools.SiteTool;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.DistributionManagement;
import org.apache.maven.model.Site;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.site.AbstractSiteMojo;
import org.apache.maven.project.MavenProject;
import org.apache.maven.scm.provider.ScmUrlUtils;
import org.apache.maven.settings.Proxy;
import org.apache.maven.settings.Server;
import org.apache.maven.settings.Settings;
import org.apache.maven.settings.crypto.DefaultSettingsDecryptionRequest;
import org.apache.maven.settings.crypto.SettingsDecrypter;
import org.apache.maven.settings.crypto.SettingsDecryptionResult;
import org.apache.maven.wagon.CommandExecutionException;
import org.apache.maven.wagon.CommandExecutor;
import org.apache.maven.wagon.ConnectionException;
import org.apache.maven.wagon.ResourceDoesNotExistException;
import org.apache.maven.wagon.TransferFailedException;
import org.apache.maven.wagon.Wagon;
import org.apache.maven.wagon.authentication.AuthenticationException;
import org.apache.maven.wagon.authentication.AuthenticationInfo;
import org.apache.maven.wagon.authorization.AuthorizationException;
import org.apache.maven.wagon.observers.Debug;
import org.apache.maven.wagon.proxy.ProxyInfo;
import org.apache.maven.wagon.repository.Repository;
import org.codehaus.plexus.configuration.xml.XmlPlexusConfiguration;
import org.codehaus.plexus.util.xml.Xpp3Dom;
import org.eclipse.aether.transport.wagon.WagonConfigurator;

/**
 * Abstract base class for deploy mojos.
 * Since 2.3 this includes {@link SiteStageMojo} and {@link SiteStageDeployMojo}.
 *
 * @author ltheussl
 * @since 2.3
 */
public abstract class AbstractDeployMojo extends AbstractSiteMojo {
    /**
     * Directory containing the generated project sites and report distributions.
     *
     * @since 2.3
     */
    @Parameter(alias = "outputDirectory", defaultValue = "${project.reporting.outputDirectory}", required = true)
    private File inputDirectory;

    /**
     * Whether to run the "chmod" command on the remote site after deploying.
     * Defaults to "true".
     *
     * @since 2.1
     */
    @Parameter(property = "maven.site.chmod", defaultValue = "true")
    private boolean chmod;

    /**
     * The mode used by the "chmod" command. Only used if chmod = true.
     * Defaults to "g+w,a+rX".
     *
     * @since 2.1
     */
    @Parameter(property = "maven.site.chmod.mode", defaultValue = "g+w,a+rX")
    private String chmodMode;

    /**
     * The options used by the "chmod" command. Only used if chmod = true.
     * Defaults to "-Rf".
     *
     * @since 2.1
     */
    @Parameter(property = "maven.site.chmod.options", defaultValue = "-Rf")
    private String chmodOptions;

    /**
     * Set this to 'true' to skip site deployment.
     *
     * @since 3.0
     */
    @Parameter(property = "maven.site.deploy.skip", defaultValue = "false")
    private boolean skipDeploy;

    /**
     * The current user system settings for use in Maven.
     */
    @Parameter(defaultValue = "${settings}", readonly = true)
    private Settings settings;

    /**
     * @since 3.0-beta-2
     */
    @Parameter(defaultValue = "${session}", readonly = true)
    protected MavenSession mavenSession;

    private String topDistributionManagementSiteUrl;

    private Site deploySite;

    @Inject
    private Map<String, Wagon> wagons;

    @Inject
    SettingsDecrypter settingsDecrypter;

    @Inject
    private WagonConfigurator wagonConfigurator;

    /**
     * {@inheritDoc}
     */
    @Override
    public void execute() throws MojoExecutionException {
        if (skip && isDeploy()) {
            getLog().info("maven.site.skip = true: Skipping site deployment");
            return;
        }

        if (skipDeploy && isDeploy()) {
            getLog().info("maven.site.deploy.skip = true: Skipping site deployment");
            return;
        }

        if (stageLocally(inputDirectory)) {
            return;
        }

        Site site = getDeploySite();

        // MSITE-874: without the Wagon SCM provider nothing here can deploy to an scm URL;
        // such sites are published by maven-scm-publish-plugin
        if (skipScmUrlWithoutWagon() && isScmUrl(site.getUrl()) && !hasWagon("scm")) {
            getLog().info("Skipping site deployment: the site URL '" + site.getUrl()
                    + "' uses the scm protocol and no Wagon provider for it is available."
                    + " Publish the site with the maven-scm-publish-plugin instead.");
            return;
        }

        deployTo(new Repository(site.getId(), site.getUrl()));
    }

    /**
     * Make sure the given URL ends with a slash.
     *
     * @param url a String
     * @return if url already ends with '/', it is returned unchanged.
     *         Otherwise, a '/' character is appended.
     */
    protected static String appendSlash(final String url) {
        if (url.endsWith("/")) {
            return url;
        } else {
            return url + "/";
        }
    }

    /**
     * Detect if the mojo is staging or deploying.
     *
     * @return <code>true</code> if the mojo is for deploy and not staging (local or deploy)
     */
    protected abstract boolean isDeploy();

    boolean stageLocally(File directory) throws MojoExecutionException {
        return false;
    }

    /**
     * Get the top distribution management site url, used for module relative path calculations.
     * This should be a top-level URL, ie above modules and locale sub-directories. Each deploy mojo
     * can tweak algorithm to determine this top site by implementing determineTopDistributionManagementSiteUrl().
     *
     * @return the site for deployment
     * @throws MojoExecutionException in case of issue
     * @see #determineTopDistributionManagementSiteUrl()
     */
    protected String getTopDistributionManagementSiteUrl() throws MojoExecutionException {
        if (topDistributionManagementSiteUrl == null) {
            topDistributionManagementSiteUrl = determineTopDistributionManagementSiteUrl();

            if (!isDeploy()) {
                getLog().debug("distributionManagement.site.url relative path: " + getDeployModuleDirectory());
            }
        }
        return topDistributionManagementSiteUrl;
    }

    protected abstract String determineTopDistributionManagementSiteUrl() throws MojoExecutionException;

    /**
     * Get the site used for deployment, with its id to look up credential settings and the target URL for deploying.
     * This should be a top-level URL, that is, above modules and locale subdirectories. Each deploy mojo
     * can tweak algorithm to determine this deploy site by implementing determineDeploySite().
     *
     * @return the site for deployment
     * @throws MojoExecutionException in case of issue
     * @see #determineDeploySite()
     */
    protected Site getDeploySite() throws MojoExecutionException {
        if (deploySite == null) {
            deploySite = determineDeploySite();
        }
        return deploySite;
    }

    protected abstract Site determineDeploySite() throws MojoExecutionException;

    /**
     * Find the relative path between the distribution URLs of the top site and the current project.
     *
     * @return the relative path or "./" if the two URLs are the same.
     * @throws MojoExecutionException in case of issue
     */
    protected String getDeployModuleDirectory() throws MojoExecutionException {
        String to = getSite(project).getUrl();

        getLog().debug("Mapping url source calculation: ");
        String from = getTopDistributionManagementSiteUrl();

        String relative = siteTool.getRelativePath(to, from);

        // SiteTool.getRelativePath() uses File.separatorChar,
        // so we need to convert '\' to '/' in order for the URL to be valid for Windows users
        relative = relative.replace('\\', '/');

        return "".equals(relative) ? "./" : relative;
    }

    /**
     * Use wagon to deploy the generated site to a given repository.
     *
     * @param repository the repository to deploy to.
     *                   This needs to contain a valid, non-null {@link Repository#getId() id}
     *                   to look up credentials for deploying, and a valid, non-null
     *                   {@link Repository#getUrl() scm url} to deploy to.
     * @throws MojoExecutionException if the deployment fails
     */
    private void deployTo(final Repository repository) throws MojoExecutionException {
        if (!inputDirectory.exists()) {
            throw new MojoExecutionException("The site does not exist, please run site:site first");
        }

        if (getLog().isDebugEnabled()) {
            getLog().debug("Deploying to '" + repository.getUrl() + "',\n    Using credentials from server id '"
                    + repository.getId() + "'");
        }

        deploy(inputDirectory, repository);
    }

    private void deploy(final File directory, final Repository repository) throws MojoExecutionException {
        // TODO: work on moving this into the deployer like the other deploy methods
        final Wagon wagon = getWagon(repository);

        try {
            ProxyInfo proxyInfo = getProxy(repository, settingsDecrypter);

            push(directory, repository, wagon, proxyInfo, getLocales(), getDeployModuleDirectory());

            if (chmod) {
                chmod(wagon, repository, chmodOptions, chmodMode);
            }
        } finally {
            try {
                wagon.disconnect();
            } catch (ConnectionException e) {
                getLog().error("Error disconnecting wagon - ignored", e);
            }
        }
    }

    /**
     * Whether the goal skips, instead of failing, when the site URL uses the scm protocol and no Wagon provider
     * handles it. Only <code>site:deploy</code> does: its URL is the project's site URL, which may be meant for
     * the Maven SCM Publish Plugin.
     *
     * @return <code>false</code> unless overridden
     */
    protected boolean skipScmUrlWithoutWagon() {
        return false;
    }

    /**
     * @param protocol the protocol of a site URL
     * @return whether a Wagon provider for the protocol is available to this plugin
     */
    boolean hasWagon(String protocol) {
        return wagons != null && wagons.containsKey(protocol);
    }

    private Wagon getWagon(final Repository repository) throws MojoExecutionException {
        String protocol = repository.getProtocol();
        if (protocol == null) {
            throw new MojoExecutionException("Unspecified protocol");
        }
        Wagon wagon = wagons.get(protocol.toLowerCase(Locale.ROOT));
        if (wagon == null) {
            throw new MojoExecutionException("Cannot find wagon which supports the requested protocol: " + protocol);
        }
        if (!wagon.supportsDirectoryCopy()) {
            throw new MojoExecutionException(
                    "Wagon protocol '" + repository.getProtocol() + "' doesn't support directory copying");
        }
        // retrieve relevant settings
        Server server = settings.getServer(repository.getId());
        // taken over from
        // https://github.com/apache/maven/blob/18a52647884dcc822eb04bf5a3265a21dc83256c/maven-core/src/main/java/org/apache/maven/internal/aether/DefaultRepositorySystemSessionFactory.java#L242
        if (server != null && server.getConfiguration() != null) {
            Xpp3Dom dom = (Xpp3Dom) server.getConfiguration();
            for (int i = dom.getChildCount() - 1; i >= 0; i--) {
                Xpp3Dom child = dom.getChild(i);
                if ("wagonProvider".equals(child.getName())) {
                    dom.removeChild(i);
                }
            }
            XmlPlexusConfiguration config = new XmlPlexusConfiguration(dom);
            try {
                // use Wagon configurator from Resolver
                wagonConfigurator.configure(wagon, config);
            } catch (Exception e) {
                throw new MojoExecutionException(
                        "Error configuring wagon with server configuration for server id '" + repository.getId() + "'",
                        e);
            }
        }
        return wagon;
    }

    public AuthenticationInfo getAuthenticationInfo(String id) {
        if (id != null) {
            List<Server> servers = settings.getServers();

            if (servers != null) {
                for (Server server : servers) {
                    if (id.equalsIgnoreCase(server.getId())) {
                        SettingsDecryptionResult result =
                                settingsDecrypter.decrypt(new DefaultSettingsDecryptionRequest(server));
                        server = result.getServer();

                        AuthenticationInfo authInfo = new AuthenticationInfo();
                        authInfo.setUserName(server.getUsername());
                        authInfo.setPassword(server.getPassword());
                        authInfo.setPrivateKey(server.getPrivateKey());
                        authInfo.setPassphrase(server.getPassphrase());

                        return authInfo;
                    }
                }
            }
        }

        return null;
    }

    private void push(
            final File inputDirectory,
            final Repository repository,
            final Wagon wagon,
            final ProxyInfo proxyInfo,
            final List<Locale> localesList,
            final String relativeDir)
            throws MojoExecutionException {
        AuthenticationInfo authenticationInfo = getAuthenticationInfo(repository.getId());
        if (authenticationInfo != null) {
            getLog().debug("authenticationInfo with id '" + repository.getId() + "'");
        }

        try {
            if (getLog().isDebugEnabled()) {
                Debug debug = new Debug();

                wagon.addSessionListener(debug);

                wagon.addTransferListener(debug);
            }

            if (proxyInfo != null) {
                getLog().debug("connect with proxyInfo");
                wagon.connect(repository, authenticationInfo, proxyInfo);
            } else if (authenticationInfo != null) {
                getLog().debug("connect with authenticationInfo and without proxyInfo");
                wagon.connect(repository, authenticationInfo);
            } else {
                getLog().debug("connect without authenticationInfo and without proxyInfo");
                wagon.connect(repository);
            }

            getLog().info("Pushing " + inputDirectory);

            for (Locale locale : localesList) {
                if (!locale.equals(SiteTool.DEFAULT_LOCALE)) {
                    getLog().info("   >>> to " + appendSlash(repository.getUrl()) + locale + "/" + relativeDir);

                    wagon.putDirectory(new File(inputDirectory, locale.toString()), locale + "/" + relativeDir);
                } else {
                    // TODO: this also uploads the non-default locales,
                    // is there a way to exclude directories in wagon?
                    getLog().info("   >>> to " + appendSlash(repository.getUrl()) + relativeDir);

                    wagon.putDirectory(inputDirectory, relativeDir);
                }
            }
        } catch (ResourceDoesNotExistException
                | TransferFailedException
                | AuthorizationException
                | ConnectionException
                | AuthenticationException e) {
            throw new MojoExecutionException("Error uploading site", e);
        }
    }

    private static void chmod(
            final Wagon wagon, final Repository repository, final String chmodOptions, final String chmodMode)
            throws MojoExecutionException {
        try {
            if (wagon instanceof CommandExecutor) {
                CommandExecutor exec = (CommandExecutor) wagon;
                exec.executeCommand("chmod " + chmodOptions + " " + chmodMode + " " + repository.getBasedir());
            }
            // else ? silently ignore, FileWagon is not a CommandExecutor!
        } catch (CommandExecutionException e) {
            throw new MojoExecutionException("Error uploading site", e);
        }
    }

    /**
     * Get proxy information.
     *
     * @param repository        the Repository to extract the ProxyInfo from
     * @param settingsDecrypter settings password decrypter
     * @return a ProxyInfo object instantiated or <code>null</code> if no matching proxy is found.
     */
    private ProxyInfo getProxy(Repository repository, SettingsDecrypter settingsDecrypter) {
        String protocol = repository.getProtocol();
        String url = repository.getUrl();

        getLog().debug("repository protocol " + protocol);

        String originalProtocol = protocol;
        // olamy: hackish here protocol (wagon hint in fact !) is dav
        // but the real protocol (transport layer) is http(s)
        // and it's the one use in wagon to find the proxy arghhh
        // so we will check both
        if ("dav".equalsIgnoreCase(protocol) && url.startsWith("dav:")) {
            url = url.substring(4);
            if (url.startsWith("http")) {
                try {
                    URL urlSite = new URL(url);
                    protocol = urlSite.getProtocol();
                    getLog().debug("found dav protocol so transform to real transport protocol " + protocol);
                } catch (MalformedURLException e) {
                    getLog().warn("fail to build URL with " + url);
                }
            }
        } else {
            getLog().debug("getProxy 'protocol': " + protocol);
        }

        if (mavenSession != null && protocol != null) {
            MavenExecutionRequest request = mavenSession.getRequest();

            if (request != null) {
                List<Proxy> proxies = request.getProxies();

                if (proxies != null) {
                    for (Proxy proxy : proxies) {
                        if (proxy.isActive()
                                && (protocol.equalsIgnoreCase(proxy.getProtocol())
                                        || originalProtocol.equalsIgnoreCase(proxy.getProtocol()))) {
                            SettingsDecryptionResult result =
                                    settingsDecrypter.decrypt(new DefaultSettingsDecryptionRequest(proxy));
                            proxy = result.getProxy();

                            ProxyInfo proxyInfo = new ProxyInfo();
                            proxyInfo.setHost(proxy.getHost());
                            // so hackish for wagon the protocol is https for site dav:
                            // dav:https://dav.codehaus.org/mojo/
                            proxyInfo.setType(protocol); // proxy.getProtocol() );
                            proxyInfo.setPort(proxy.getPort());
                            proxyInfo.setNonProxyHosts(proxy.getNonProxyHosts());
                            proxyInfo.setUserName(proxy.getUsername());
                            proxyInfo.setPassword(proxy.getPassword());

                            getLog().debug("found proxyInfo "
                                    + ("host:port " + proxyInfo.getHost() + ":" + proxyInfo.getPort() + ", "
                                            + proxyInfo.getUserName()));

                            return proxyInfo;
                        }
                    }
                }
            }
        }
        getLog().debug("getProxy 'protocol': " + protocol + " no ProxyInfo found");
        return null;
    }

    /**
     * Extract the distributionManagement site from the given MavenProject.
     *
     * @param project the MavenProject. Not null.
     * @return the project site. Not null.
     *         Also site.getUrl() and site.getId() are guaranteed to be not null.
     * @throws MojoExecutionException if any of the site info is missing.
     */
    protected static Site getSite(final MavenProject project) throws MojoExecutionException {
        final DistributionManagement distributionManagement = project.getDistributionManagement();

        if (distributionManagement == null) {
            throw new MojoExecutionException("Missing distribution management in project " + getFullName(project));
        }

        final Site site = distributionManagement.getSite();

        if (site == null) {
            throw new MojoExecutionException(
                    "Missing site information in the distribution management of the project " + getFullName(project));
        }

        if (site.getUrl() == null || site.getId() == null) {
            throw new MojoExecutionException(
                    "Missing site data: specify url and id for project " + getFullName(project));
        }

        return site;
    }

    private static String getFullName(MavenProject project) {
        return project.getName() + " (" + project.getGroupId() + ':' + project.getArtifactId() + ':'
                + project.getVersion() + ')';
    }

    /**
     * Extracts the provider-specific URL from an SCM URL for comparison purposes.
     * For non-SCM URLs, returns the original URL.
     * For SCM URLs with SCP-like syntax (e.g., git@github.com:user/repo.git),
     * converts them to a comparable format.
     * For hierarchical SCM systems like SVN, normalizes the scheme to enable
     * proper comparison of URLs that differ only in http vs https.
     *
     * @param url the URL to process
     * @return the provider-specific URL for SCM URLs, or the original URL otherwise
     */
    static String extractComparableUrl(String url) {
        if (url != null && url.startsWith("scm:")) {
            try {
                // Extract the SCM provider (e.g., "git", "svn")
                String provider = ScmUrlUtils.getProvider(url);

                // Extract the provider-specific part of the SCM URL
                // For example: "scm:git:https://github.com/user/repo.git" -> "https://github.com/user/repo.git"
                String providerSpecificPart = ScmUrlUtils.getProviderSpecificPart(url);
                if (providerSpecificPart != null && !providerSpecificPart.isEmpty()) {
                    // Handle SCP-like Git syntax (e.g., git@github.com:user/repo.git or user@host:path)
                    // Convert it to a more standard format for comparison
                    // Note: This is a heuristic check - we look for the pattern of user@host:path
                    // where the colon comes after the @ symbol and is followed by a path
                    if (providerSpecificPart.contains("@")
                            && !providerSpecificPart.startsWith("http://")
                            && !providerSpecificPart.startsWith("https://")
                            && !providerSpecificPart.startsWith("ssh://")) {
                        // Find the @ symbol and look for the first : after it that's not part of a URL scheme
                        int atIndex = providerSpecificPart.lastIndexOf('@');
                        int colonIndex;
                        if (atIndex >= 0
                                && atIndex + 1 < providerSpecificPart.length()
                                && providerSpecificPart.charAt(atIndex + 1) == '[') {
                            int closingBracket = providerSpecificPart.indexOf(']', atIndex + 1);
                            colonIndex = closingBracket > 0 ? providerSpecificPart.indexOf(':', closingBracket) : -1;
                        } else {
                            colonIndex = atIndex >= 0 ? providerSpecificPart.indexOf(':', atIndex) : -1;
                        }

                        // Verify this looks like SCP syntax: user@host:path
                        // The colon should come after @ and before the end
                        if (atIndex >= 0
                                && colonIndex > atIndex + 1
                                && colonIndex < providerSpecificPart.length() - 1) {
                            String host = providerSpecificPart.substring(atIndex + 1, colonIndex);
                            String path = providerSpecificPart.substring(colonIndex + 1);
                            // Convert to a pseudo-URL format for comparison
                            return "ssh://" + host + "/" + path;
                        }
                    }

                    // For hierarchical VCS systems like SVN, normalize the scheme to allow
                    // comparison of URLs that differ only in http vs https
                    // SVN repositories can be accessed via both protocols and should be considered the same
                    if ("svn".equalsIgnoreCase(provider) && providerSpecificPart.startsWith("https://")) {
                        // Normalize https to http for SVN URLs to enable proper comparison
                        return "http" + providerSpecificPart.substring(5);
                    }

                    // Return the provider-specific part as-is for standard URLs or
                    // if SCP syntax conversion is not applicable
                    return providerSpecificPart;
                }
            } catch (IllegalArgumentException e) {
                // Malformed SCM URL; fall back to original URL
                return url;
            }
        }
        return url;
    }

    /**
     * Returns whether a child repository lies within a parent repository, which is what makes them one site
     * to deploy. The host and port must match and the child path must be the parent path or below it.
     * <p>
     * Host, scheme and port alone do not tell them apart: two repositories on the same forge, such as
     * {@code github.com/org/parent.git} and {@code github.com/org/child.git}, share all three and are still
     * unrelated sites. This is stricter than {@link URIPathDescriptor#sameSite}, so it applies only to SCM
     * URLs, where the path names the repository.
     *
     * @param parentUri the site URI of the parent project
     * @param childUri the site URI of the child project
     * @return {@code true} if both URIs describe the same site
     */
    static boolean isScmUrl(String url) {
        return url != null && url.startsWith("scm:");
    }

    static boolean isSameRepositoryPath(URI parentUri, URI childUri) {
        if (!Objects.equals(parentUri.getHost(), childUri.getHost()) || parentUri.getPort() != childUri.getPort()) {
            return false;
        }

        String parentPath = stripTrailingSlash(parentUri.getPath());
        String childPath = stripTrailingSlash(childUri.getPath());
        if (parentPath == null || childPath == null) {
            // an opaque URI neither the SCM unwrapping nor URI parsing could resolve; treat the sites as separate
            return false;
        }

        // compare whole segments, so that /foo does not contain /foobar
        return childPath.equals(parentPath) || childPath.startsWith(parentPath + "/");
    }

    private static String stripTrailingSlash(String path) {
        if (path != null && path.endsWith("/")) {
            return path.substring(0, path.length() - 1);
        }
        return path;
    }

    /**
     * Extract the distributionManagement site of the top level parent of the given MavenProject.
     * This climbs up the project hierarchy and returns the site of the last project
     * for which {@link #getSite(org.apache.maven.project.MavenProject)} returns a site that resides in the
     * same site. Notice that it doesn't take into account if the parent is in the reactor or not.
     *
     * @param project the MavenProject. Not <code>null</code>.
     * @return the top level site. Not <code>null</code>.
     *         Also site.getUrl() and site.getId() are guaranteed to be not <code>null</code>.
     * @throws MojoExecutionException if no site info is found in the tree.
     * @see URIPathDescriptor#sameSite(java.net.URI)
     */
    protected MavenProject getTopLevelProject(MavenProject project) throws MojoExecutionException {
        Site site = getSite(project);

        MavenProject parent = project;

        while (parent.getParent() != null) {
            MavenProject oldProject = parent;
            // MSITE-585, MNG-1943
            parent = parent.getParent();

            Site oldSite = site;

            try {
                site = getSite(parent);
            } catch (MojoExecutionException e) {
                return oldProject;
            }

            // MSITE-600
            // MSITE-1033: For SCM URLs, extract the provider-specific part for comparison
            String siteUrlToCompare = extractComparableUrl(site.getUrl());
            String oldSiteUrlToCompare = extractComparableUrl(oldSite.getUrl());

            URIPathDescriptor siteURI = new URIPathDescriptor(URIEncoder.encodeURI(siteUrlToCompare), "");
            URIPathDescriptor oldSiteURI = new URIPathDescriptor(URIEncoder.encodeURI(oldSiteUrlToCompare), "");

            // an SCM URL names a repository, so the path decides; a deployment URL keeps the older, looser
            // rule, under which a child may sit anywhere on the same server and still be one site
            boolean sameSite = isScmUrl(site.getUrl()) || isScmUrl(oldSite.getUrl())
                    ? isSameRepositoryPath(siteURI.getBaseURI(), oldSiteURI.getBaseURI())
                    : siteURI.sameSite(oldSiteURI.getBaseURI());

            // MSITE-948: a parent declaring child.site.url.inherit.append.path="false" says its children do not
            // live below its own site, so a child with a site url outside of the parent's one is not a part of it
            if (sameSite
                    && !site.isChildSiteUrlInheritAppendPath()
                    && !isSameRepositoryPath(siteURI.getBaseURI(), oldSiteURI.getBaseURI())) {
                sameSite = false;
            }

            if (!sameSite) {
                return oldProject;
            }
        }

        return parent;
    }

    private static class URIEncoder {
        private static final String MARK = "-_.!~*'()";
        private static final String RESERVED = ";/?:@&=+$,";

        private static String encodeURI(final String uriString) {
            final char[] chars = uriString.toCharArray();
            final StringBuilder uri = new StringBuilder(chars.length);

            // MSITE-750: wagon dav: pseudo-protocol
            if (uriString.startsWith("dav:http")) {
                // transform dav:http to dav-http
                chars[3] = '-';
            }

            for (char c : chars) {
                if ((c >= '0' && c <= '9')
                        || (c >= 'a' && c <= 'z')
                        || (c >= 'A' && c <= 'Z')
                        || MARK.indexOf(c) != -1
                        || RESERVED.indexOf(c) != -1) {
                    uri.append(c);
                } else {
                    uri.append('%');
                    uri.append(Integer.toHexString((int) c));
                }
            }
            return uri.toString();
        }
    }
}
