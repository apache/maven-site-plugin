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
package org.apache.maven.plugins.site.run;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;
import org.apache.maven.doxia.siterenderer.DocumentRenderingContext;
import org.apache.maven.doxia.siterenderer.SiteRenderer;
import org.apache.maven.doxia.siterenderer.SiteRenderingContext;
import org.apache.maven.doxia.tools.SiteTool;
import org.apache.maven.plugin.logging.SystemStreamLog;
import org.apache.maven.plugins.site.render.ReportDocumentRenderer;
import org.apache.maven.reporting.MavenReport;
import org.apache.maven.reporting.exec.MavenReportExecution;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests for {@link DoxiaHandler}.
 */
class DoxiaHandlerTest {

    private static final String REPORT = "apidocs/index.html";

    private static final String MOJO_THREAD = "mojo";

    @TempDir
    private Path outputDirectory;

    private HttpServer server;

    private ExecutorService mojoThread;

    @BeforeEach
    void startServer() throws Exception {
        List<Locale> locales = Arrays.asList(SiteTool.DEFAULT_LOCALE, Locale.GERMAN);
        Map<String, DoxiaBean> contexts = new HashMap<>();
        contexts.put("default", externalReport(SiteTool.DEFAULT_LOCALE, outputDirectory));
        contexts.put("de", externalReport(Locale.GERMAN, outputDirectory.resolve("de")));

        mojoThread = Executors.newSingleThreadExecutor(runnable -> new Thread(runnable, MOJO_THREAD));
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(
                "/",
                new DoxiaHandler(
                        outputDirectory.toFile(),
                        mock(SiteRenderer.class),
                        contexts,
                        locales,
                        mojoThread,
                        new SystemStreamLog()));
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        mojoThread.shutdownNow();
    }

    /**
     * Nothing else generates an external report, such as Javadoc, before its page is requested.
     */
    @Test
    void generatesExternalReportOnRequest() throws Exception {
        assertEquals("200 report ", get("/" + REPORT));
    }

    @Test
    void servesExternalReportOfRequestedLocale() throws Exception {
        assertEquals("200 report de", get("/de/" + REPORT));
    }

    /**
     * Creates a report that writes its own page when it is generated.
     */
    private static DoxiaBean externalReport(Locale locale, Path reportDirectory) throws Exception {
        MavenReport report = mock(MavenReport.class);
        when(report.isExternalReport()).thenReturn(true);
        when(report.getName(any())).thenReturn("External");
        when(report.getReportOutputDirectory()).thenReturn(reportDirectory.toFile());
        doAnswer(invocation -> {
                    assertEquals(MOJO_THREAD, Thread.currentThread().getName());
                    Path page = reportDirectory.resolve(REPORT);
                    Files.createDirectories(page.getParent());
                    return Files.write(page, ("report " + locale).getBytes(StandardCharsets.UTF_8));
                })
                .when(report)
                .generate(any(), any(), any());

        SiteRenderingContext context = new SiteRenderingContext();
        context.setLocale(locale);
        DocumentRenderingContext documentContext =
                new DocumentRenderingContext(reportDirectory.toFile(), "apidocs/index", "external");
        return new DoxiaBean(
                context,
                Collections.singletonMap(
                        REPORT,
                        new ReportDocumentRenderer(
                                new MavenReportExecution(report), documentContext, new SystemStreamLog())));
    }

    private String get(String path) throws Exception {
        URL url = new URL(
                "http", server.getAddress().getHostString(), server.getAddress().getPort(), path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        int status = connection.getResponseCode();
        try (InputStream in = status < 400 ? connection.getInputStream() : connection.getErrorStream()) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                body.write(buffer, 0, read);
            }
            return status + " " + new String(body.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
