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
package org.apache.maven.plugins.site.render;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.maven.doxia.parser.Parser;
import org.apache.maven.doxia.siterenderer.ParserConfigurator;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.codehaus.plexus.PlexusContainer;
import org.codehaus.plexus.classworlds.realm.ClassRealm;
import org.codehaus.plexus.component.configurator.ComponentConfigurationException;
import org.codehaus.plexus.component.configurator.ComponentConfigurator;
import org.codehaus.plexus.component.repository.exception.ComponentLifecycleException;
import org.codehaus.plexus.component.repository.exception.ComponentLookupException;
import org.codehaus.plexus.configuration.PlexusConfiguration;
import org.codehaus.plexus.configuration.PlexusConfigurationException;

/**
 * Configures a parser based on a {@link PlexusConfiguration} for a particular parser id and optionally matching one of multiple patterns.
 * It internally leverages the {@link ComponentConfigurator} for calling the right methods inside the parser implementation.
 */
public class ParserConfiguratorImpl implements ParserConfigurator, Closeable {
    /** The default of the Site Renderer for {@code emitComments}. */
    private static final boolean DEFAULT_EMIT_COMMENTS = false;

    /** The default of the Site Renderer for {@code emitAnchorsForIndexableEntries}. */
    private static final boolean DEFAULT_EMIT_ANCHORS_FOR_INDEXABLE_ENTRIES = true;

    private static final class ParserConfigurationKey {

        ParserConfigurationKey(String parserId, PlexusConfiguration patternsConfiguration) {
            this(parserId, PlexusConfigurationUtils.getStringArrayValues(patternsConfiguration));
        }

        ParserConfigurationKey(String parserId, Collection<String> patterns) {
            this.parserId = parserId;
            matchers = patterns.stream()
                    .map(p -> createMatcher(p, File.separatorChar))
                    .collect(Collectors.toList());
        }

        private final String parserId;

        /**
         * List of matchers for all of the patterns passed to the constructor
         */
        private List<Predicate<Path>> matchers;

        /**
         * Returns {@code true} if this configuration is meant for the given parser and the given file path matches
         * one of its patterns (or it has no patterns at all).
         * @param parserId the id of the parser used for the file
         * @param filePath the file path to check
         * @return {@code true} if the parser id is equal and the file path matches at least one of the patterns,
         *         {@code false} otherwise.
         * @throws  IllegalArgumentException
         *          If one of the patterns does not comply with the form: {@code syntax:pattern}
         * @throws  java.util.regex.PatternSyntaxException
         *          If one of the regex patterns is invalid
         * @throws  UnsupportedOperationException
         *          If one of the patterns syntax prefix is not known to the implementation
         * @see FileSystem#getPathMatcher(String)
         */
        public boolean matches(String parserId, Path filePath) {
            if (!this.parserId.equals(parserId)) {
                return false;
            }
            if (matchers.isEmpty()) {
                return true; // no patterns mean always match
            }
            return matchers.stream().anyMatch(m -> m.test(filePath));
        }
    }

    private static final String REGEX_SYNTAX_PREFIX = "regex:";

    /**
     * Creates a matcher for a pattern of the form {@code syntax:pattern}. A {@code regex:} pattern is matched against
     * the path with {@code separator} replaced by {@code /}, so that the same regex works on every platform.
     * All other syntaxes are handled by {@link FileSystem#getPathMatcher(String)}.
     * @param pattern the pattern including its syntax prefix
     * @param separator the file separator of the platform
     * @return the matcher
     */
    static Predicate<Path> createMatcher(String pattern, char separator) {
        if (pattern.startsWith(REGEX_SYNTAX_PREFIX)) {
            Pattern regex = Pattern.compile(pattern.substring(REGEX_SYNTAX_PREFIX.length()));
            return path ->
                    regex.matcher(path.toString().replace(separator, '/')).matches();
        }
        if (pattern.indexOf(':') <= 0) {
            throw new IllegalArgumentException(
                    "Pattern '" + pattern + "' lacks the syntax, for example 'glob:" + pattern + "'");
        }
        PathMatcher matcher = FileSystems.getDefault().getPathMatcher(pattern);
        return matcher::matches;
    }

    private final ClassRealm pluginClassRealm;
    private final PlexusContainer plexusContainer;
    private final ComponentConfigurator componentConfigurator;

    /** The configurations in declaration order; the first matching one wins. */
    private final List<Map.Entry<ParserConfigurationKey, PlexusConfiguration>> parserConfigurations;

    /**
     * @param parserConfigurations one child per parser id, which holds the configurations of that parser; may be
     *            {@code null}. The raw configuration, because Sisu before 0.9 (Maven before 3.9.6) converts a map of
     *            lists to a map of {@code null} values.
     * @param plexusContainer the container to look up the {@link ComponentConfigurator} in
     * @param mojoDescriptor the descriptor of the mojo that renders the site
     * @throws ComponentLookupException if there is no matching {@link ComponentConfigurator}
     */
    public ParserConfiguratorImpl(
            PlexusConfiguration parserConfigurations, PlexusContainer plexusContainer, MojoDescriptor mojoDescriptor)
            throws ComponentLookupException {
        this.parserConfigurations = new ArrayList<>();
        if (parserConfigurations != null) {
            for (PlexusConfiguration parserConfigurationPerId : parserConfigurations.getChildren()) {
                String parserId = parserConfigurationPerId.getName();
                for (PlexusConfiguration configuration : parserConfigurationPerId.getChildren()) {
                    ParserConfigurationKey key =
                            new ParserConfigurationKey(parserId, configuration.getChild("patterns", false));
                    try {
                        // the patterns are no parser property
                        this.parserConfigurations.add(new AbstractMap.SimpleImmutableEntry<>(
                                key, PlexusConfigurationUtils.copyWithoutChildren(configuration, "patterns")));
                    } catch (PlexusConfigurationException e) {
                        throw new IllegalArgumentException("Invalid configuration for parser " + parserId, e);
                    }
                }
            }
        }
        pluginClassRealm = mojoDescriptor.getRealm();
        this.plexusContainer = plexusContainer;
        componentConfigurator = getComponentConfigurator(mojoDescriptor.getComponentConfigurator());
    }

    ComponentConfigurator getComponentConfigurator(String configuratorId) throws ComponentLookupException {
        // logic copied from
        // https://github.com/apache/maven/blob/267de063eec17111688fd1a27d4e3aae6c8d0c51/maven-core/src/main/java/org/apache/maven/plugin/internal/DefaultMavenPluginManager.java#L696C9-L700C10
        if (configuratorId == null || configuratorId.isEmpty()) {
            configuratorId = "basic"; // TODO: support v4
        }
        return plexusContainer.lookup(ComponentConfigurator.class, configuratorId);
    }

    public void configureParser(PlexusConfiguration configuration, Parser parser)
            throws ComponentConfigurationException {
        // Parsers are singletons shared by all source files, and the renderer resets these two properties only for
        // files without a matching configuration, so a value set for an earlier file must not leak into this one
        parser.setEmitComments(DEFAULT_EMIT_COMMENTS);
        parser.setEmitAnchorsForIndexableEntries(DEFAULT_EMIT_ANCHORS_FOR_INDEXABLE_ENTRIES);
        componentConfigurator.configureComponent(parser, configuration, pluginClassRealm);
    }

    @Override
    public void close() throws IOException {
        try {
            plexusContainer.release(componentConfigurator);
        } catch (ComponentLifecycleException e) {
            throw new IOException(e);
        }
    }

    @Override
    public boolean configure(String parserId, Path filePath, Parser parser) {
        Optional<PlexusConfiguration> config = parserConfigurations.stream()
                .filter(c -> c.getKey().matches(parserId, filePath))
                .findFirst()
                .map(Map.Entry::getValue);
        config.ifPresent(c -> {
            try {
                configureParser(c, parser);
            } catch (ComponentConfigurationException e) {
                throw new IllegalStateException("Could not configure parser " + parser, e);
            }
        });
        return config.isPresent();
    }
}
