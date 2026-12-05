/*
 * SteVe - SteckdosenVerwaltung - https://github.com/steve-community/steve
 * Copyright (C) 2013-2026 SteVe Community Team
 * All Rights Reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package de.rwth.idsg.steve.web.api;

import de.rwth.idsg.steve.config.ApiDocsConfiguration;
import de.rwth.idsg.steve.config.SteveProperties;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static jooq.steve.db.Tables.WEB_USER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class WebUsersRestControllerTest {

    private static final String ADMIN_API_PASSWORD = "administrator-test-secret";
    private static final String API_PASSWORD = "initial-test-api-secret";
    private static final String NEW_API_PASSWORD = "rotated-test-api-secret";
    private static final String BASE = "/api/v1/webUsers";

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();
    private final String username = "account-test-" + UUID.randomUUID();

    @LocalServerPort
    private int port;

    @Autowired
    private ServerProperties serverProperties;

    @Autowired
    private SteveProperties properties;

    @Autowired
    private DSLContext database;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private WebApplicationContext context;

    private String originalAdminApiPassword;

    @BeforeEach
    public void setUp() {
        var admin = database.selectFrom(WEB_USER).where(WEB_USER.USERNAME.eq(properties.getAuth().getUsername()));
        originalAdminApiPassword = admin.fetchSingle().getApiPassword();
        database.update(WEB_USER).set(WEB_USER.API_PASSWORD, encoder.encode(ADMIN_API_PASSWORD))
            .where(WEB_USER.USERNAME.eq(properties.getAuth().getUsername())).execute();
    }

    @AfterEach
    public void cleanUp() {
        database.update(WEB_USER).set(WEB_USER.API_PASSWORD, originalAdminApiPassword)
            .where(WEB_USER.USERNAME.eq(properties.getAuth().getUsername())).execute();
        database.deleteFrom(WEB_USER).where(WEB_USER.USERNAME.eq(username)).execute();
    }

    @Test
    public void accountLifecycleAndAdministrativeAccess() throws Exception {
        var createBody = """
            {"username":"%s","password":"manager-test-secret","enabled":true,"apiAccess":true,
             "apiPassword":"%s","authorities":[]}
            """.formatted(username, API_PASSWORD);

        var created = admin("POST", BASE, createBody);
        assertEquals(201, created.statusCode(), created.body());
        var metadata = mapper.readTree(created.body());
        assertTrue(metadata.get("apiAccess").asBoolean());
        assertFalse(metadata.has("password"));
        assertFalse(metadata.has("apiPassword"));

        String resource = BASE + "/" + metadata.get("id").asInt();
        assertEquals(200, admin("GET", BASE, null).statusCode());
        assertEquals(200, admin("GET", resource, null).statusCode());
        assertEquals(422, admin("POST", BASE, createBody).statusCode());
        assertEquals(400, admin("PUT", resource,
            "{\"enabled\":true,\"apiAccess\":true,\"authorities\":[\"SUPERUSER\"]}").statusCode());
        assertEquals(403, send("GET", BASE, null, username, API_PASSWORD).statusCode());

        var invalid = admin("POST", resource + "/password", "{\"password\":\"short\"}");
        assertEquals(400, invalid.statusCode());
        assertFalse(invalid.body().contains("\"short\""));

        assertEquals(204, admin("POST", resource + "/password",
            "{\"apiPassword\":\"%s\"}".formatted(NEW_API_PASSWORD)).statusCode());
        assertEquals(401, send("GET", BASE, null, username, API_PASSWORD).statusCode());
        assertEquals(403, send("GET", BASE, null, username, NEW_API_PASSWORD).statusCode());

        var disabled = admin("PUT", resource, "{\"enabled\":true,\"apiAccess\":false,\"authorities\":[]}");
        assertEquals(200, disabled.statusCode(), disabled.body());
        assertFalse(mapper.readTree(disabled.body()).get("apiAccess").asBoolean());
        assertEquals(401, send("GET", BASE, null, username, NEW_API_PASSWORD).statusCode());
        assertEquals(400, admin("PUT", resource,
            "{\"enabled\":true,\"apiAccess\":true,\"authorities\":[]}").statusCode());
        assertEquals(200, admin("PUT", resource, """
            {"enabled":true,"apiAccess":true,"apiPassword":"%s","authorities":[]}
            """.formatted(NEW_API_PASSWORD)).statusCode());
        assertEquals(403, send("GET", BASE, null, username, NEW_API_PASSWORD).statusCode());
        assertEquals(200, admin("PUT", resource,
            "{\"enabled\":false,\"apiAccess\":true,\"authorities\":[]}").statusCode());
        assertEquals(401, send("GET", BASE, null, username, NEW_API_PASSWORD).statusCode());
        assertEquals(204, admin("DELETE", resource, null).statusCode());
        assertEquals(404, admin("GET", resource, null).statusCode());
    }

    @Test
    public void protectsTheOnlyAdministrator() throws Exception {
        String username = properties.getAuth().getUsername();
        int id = database.select(WEB_USER.WEB_USER_PK).from(WEB_USER)
            .where(WEB_USER.USERNAME.eq(username)).fetchSingle().value1();
        String resource = BASE + "/" + id;

        assertEquals(400, admin("DELETE", resource, null).statusCode());
        assertEquals(400, admin("PUT", resource,
            "{\"enabled\":false,\"apiAccess\":true,\"authorities\":[\"ADMIN\"]}").statusCode());
        assertEquals(400, admin("PUT", resource,
            "{\"enabled\":true,\"apiAccess\":true,\"authorities\":[]}").statusCode());
        assertEquals(200, admin("GET", resource, null).statusCode());
    }

    @Test
    public void documentsTheOperationsAndWriteOnlyCredentials() throws Exception {
        var result = MockMvcBuilders.webAppContextSetup(context).build()
            .perform(get(ApiDocsConfiguration.API_DOCS_PATH + "/admin"))
            .andExpect(status().isOk())
            .andReturn();
        var spec = mapper.readTree(result.getResponse().getContentAsString());
        var paths = spec.get("paths");
        assertTrue(paths.get(BASE).has("get"));
        assertTrue(paths.get(BASE).has("post"));
        assertTrue(paths.get(BASE + "/{webUserPk}").has("get"));
        assertTrue(paths.get(BASE + "/{webUserPk}").has("put"));
        assertTrue(paths.get(BASE + "/{webUserPk}").has("delete"));
        assertTrue(paths.get(BASE + "/{webUserPk}/password").has("post"));

        var schemas = spec.get("components").get("schemas");
        assertTrue(schemas.get("WebUserCreate").get("properties").get("password").get("writeOnly").asBoolean());
        assertTrue(schemas.get("WebUserUpdate").get("properties").get("apiPassword").get("writeOnly").asBoolean());
        assertFalse(schemas.get("WebUserOverview").get("properties").has("password"));
    }

    private HttpResponse<String> admin(String method, String route, String body) throws Exception {
        return send(method, route, body, properties.getAuth().getUsername(), ADMIN_API_PASSWORD);
    }

    private HttpResponse<String> send(String method, String route, String body, String user, String password)
        throws Exception {
        String authorization = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        URI uri = URI.create("http://localhost:" + port + serverProperties.getServlet().getContextPath() + route);
        var request = HttpRequest.newBuilder(uri)
            .header("Authorization", "Basic " + authorization)
            .header("Content-Type", "application/json")
            .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
            .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
