package io.github.dkruempe.kb.mcp.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import tools.jackson.databind.ObjectMapper;

class OAuthControllerTest {

    private static final String REDIRECT = "https://client.example.org/callback";
    private static final String VERIFIER =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";
    private static final String CHALLENGE = challenge(VERIFIER);

    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        KbProperties properties = new KbProperties();
        properties.getMcp().getOauth().setEnabled(true);
        properties.getMcp().getOauth().setPassword("operator-secret");
        OAuthStore store = new OAuthStore(List.of("mcp:read"), 60, 3600, 86_400);
        mvc = MockMvcBuilders.standaloneSetup(new OAuthController(store, properties)).build();
    }

    @Test
    void publishesAuthorizationServerMetadata() throws Exception {
        mvc.perform(get("/.well-known/oauth-authorization-server"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("http://localhost"))
                .andExpect(jsonPath("$.authorization_endpoint")
                        .value("http://localhost/oauth/authorize"))
                .andExpect(jsonPath("$.token_endpoint").value("http://localhost/oauth/token"))
                .andExpect(jsonPath("$.registration_endpoint")
                        .value("http://localhost/oauth/register"))
                .andExpect(jsonPath("$.code_challenge_methods_supported[0]").value("S256"))
                .andExpect(jsonPath("$.grant_types_supported[1]").value("refresh_token"));
    }

    @Test
    void registersPublicClient() throws Exception {
        MvcResult result = mvc.perform(post("/oauth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"client_name":"Laptop","redirect_uris":["http://127.0.0.1:6274/cb"],
                                 "token_endpoint_auth_method":"none"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.client_id").isNotEmpty())
                .andExpect(jsonPath("$.client_secret").doesNotExist())
                .andReturn();
        String clientId = clientId(result);
        assertThat(clientId).isNotBlank();
    }

    @Test
    void rejectsInsecureRegistration() throws Exception {
        mvc.perform(post("/oauth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"redirect_uris":["http://client.example.org/cb"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_redirect_uri"));

        mvc.perform(post("/oauth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"redirect_uris":["https://client.example.org/cb"],
                                 "grant_types":["client_credentials"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_client_metadata"));
    }

    @Test
    void authorizeRejectsMissingPkce() throws Exception {
        String clientId = registerPublicClient();
        mvc.perform(get("/oauth/authorize")
                        .param("response_type", "code")
                        .param("client_id", clientId)
                        .param("redirect_uri", REDIRECT))
                .andExpect(status().isFound())
                .andExpect(header().string("Location",
                        org.hamcrest.Matchers.containsString("error=invalid_request")))
                .andExpect(header().string("Location",
                        org.hamcrest.Matchers.containsString("code_challenge")));
    }

    @Test
    void authorizeRejectsUnregisteredRedirect() throws Exception {
        String clientId = registerPublicClient();
        mvc.perform(get("/oauth/authorize")
                        .param("response_type", "code")
                        .param("client_id", clientId)
                        .param("redirect_uri", "https://evil.example/cb")
                        .param("code_challenge", CHALLENGE)
                        .param("code_challenge_method", "S256"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Authorization error")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("evil.example"))));
    }

    @Test
    void fullAuthorizationCodeFlowIssuesTokens() throws Exception {
        String clientId = registerPublicClient();
        String location = authorize(clientId, "operator-secret");
        String code = query(location, "code");
        assertThat(code).isNotBlank();
        assertThat(query(location, "state")).isEqualTo("state-1");

        MvcResult tokens = mvc.perform(post("/oauth/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("client_id", clientId)
                        .param("code", code)
                        .param("redirect_uri", REDIRECT)
                        .param("code_verifier", VERIFIER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token_type").value("Bearer"))
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.refresh_token").isNotEmpty())
                .andExpect(jsonPath("$.scope").value("mcp:read"))
                .andReturn();
        String access = json.readTree(tokens.getResponse().getContentAsString())
                .path("access_token").asText();
        String refresh = json.readTree(tokens.getResponse().getContentAsString())
                .path("refresh_token").asText();
        assertThat(access).isNotBlank();

        mvc.perform(post("/oauth/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "refresh_token")
                        .param("client_id", clientId)
                        .param("refresh_token", refresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty());

        // The authorization code is single-use.
        mvc.perform(post("/oauth/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("client_id", clientId)
                        .param("code", code)
                        .param("redirect_uri", REDIRECT)
                        .param("code_verifier", VERIFIER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"));
    }

    @Test
    void wrongPasswordDoesNotIssueACode() throws Exception {
        String clientId = registerPublicClient();
        mvc.perform(post("/oauth/authorize")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("response_type", "code")
                        .param("client_id", clientId)
                        .param("redirect_uri", REDIRECT)
                        .param("code_challenge", CHALLENGE)
                        .param("code_challenge_method", "S256")
                        .param("scope", "mcp:read")
                        .param("password", "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Wrong password")));
    }

    @Test
    void tokenEndpointRejectsWrongPkceAndUnknownClients() throws Exception {
        String clientId = registerPublicClient();
        String location = authorize(clientId, "operator-secret");
        String code = query(location, "code");

        mvc.perform(post("/oauth/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("client_id", clientId)
                        .param("code", code)
                        .param("redirect_uri", REDIRECT)
                        .param("code_verifier", VERIFIER + "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_grant"))
                .andExpect(jsonPath("$.error_description")
                        .value(org.hamcrest.Matchers.containsString("PKCE")));

        mvc.perform(post("/oauth/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("client_id", "unknown")
                        .param("code", "x")
                        .param("redirect_uri", REDIRECT)
                        .param("code_verifier", VERIFIER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"));

        mvc.perform(post("/oauth/token")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "client_credentials")
                        .param("client_id", clientId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("unsupported_grant_type"));
    }

    @Test
    void confidentialClientUsesBasicAuthentication() throws Exception {
        MvcResult registered = mvc.perform(post("/oauth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"client_name":"Server","redirect_uris":["https://client.example.org/callback"],
                                 "token_endpoint_auth_method":"client_secret_basic"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        var body = json.readTree(registered.getResponse().getContentAsString());
        String clientId = body.path("client_id").asText();
        String secret = body.path("client_secret").asText();
        assertThat(secret).isNotBlank();

        String basic = Base64.getEncoder().encodeToString(
                (clientId + ":" + secret).getBytes(StandardCharsets.UTF_8));
        String location = authorize(clientId, "operator-secret");
        mvc.perform(post("/oauth/token")
                        .header("Authorization", "Basic " + basic)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "authorization_code")
                        .param("code", query(location, "code"))
                        .param("redirect_uri", REDIRECT)
                        .param("code_verifier", VERIFIER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty());

        mvc.perform(post("/oauth/token")
                        .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(
                                (clientId + ":wrong").getBytes(StandardCharsets.UTF_8)))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("grant_type", "refresh_token")
                        .param("refresh_token", "whatever"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("invalid_client"));
    }

    @Test
    void consentPageEscapesClientName() throws Exception {
        MvcResult registered = mvc.perform(post("/oauth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"client_name":"<script>alert(1)</script>",
                                 "redirect_uris":["https://client.example.org/callback"],
                                 "token_endpoint_auth_method":"none"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        mvc.perform(get("/oauth/authorize")
                        .param("response_type", "code")
                        .param("client_id", clientId(registered))
                        .param("redirect_uri", REDIRECT)
                        .param("code_challenge", CHALLENGE)
                        .param("code_challenge_method", "S256"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("<script>alert(1)</script>"))))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "&lt;script&gt;")));
    }

    private String registerPublicClient() throws Exception {
        MvcResult result = mvc.perform(post("/oauth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"client_name":"Laptop","redirect_uris":["https://client.example.org/callback"],
                                 "token_endpoint_auth_method":"none"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        return clientId(result);
    }

    private String authorize(String clientId, String password) throws Exception {
        MvcResult result = mvc.perform(post("/oauth/authorize")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("response_type", "code")
                        .param("client_id", clientId)
                        .param("redirect_uri", REDIRECT)
                        .param("state", "state-1")
                        .param("code_challenge", CHALLENGE)
                        .param("code_challenge_method", "S256")
                        .param("scope", "mcp:read")
                        .param("password", password))
                .andExpect(status().isFound())
                .andExpect(header().string("Location",
                        org.hamcrest.Matchers.startsWith(REDIRECT + "?")))
                .andReturn();
        return result.getResponse().getHeader("Location");
    }

    private String clientId(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString())
                .path("client_id").asText();
    }

    private static String query(String location, String name) {
        String query = location.substring(location.indexOf('?') + 1);
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if (pair.length == 2 && pair[0].equals(name)) {
                return java.net.URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
