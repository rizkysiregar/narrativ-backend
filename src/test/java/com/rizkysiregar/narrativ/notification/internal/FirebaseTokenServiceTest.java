package com.rizkysiregar.narrativ.notification.internal;

import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FirebaseTokenServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void readsProjectIdFromTheKeyFile() throws Exception {
        Path file = tempDir.resolve("credentials.json");
        Files.writeString(file, serviceAccountJson("narrativ-prod"));

        FirebaseTokenService service = new FirebaseTokenService(file.toString(), "");

        assertEquals("narrativ-prod", service.getProjectId());
    }

    @Test
    void readsTheKeyFromJsonWhenThereIsNoFile() throws Exception {
        FirebaseTokenService service = new FirebaseTokenService("", serviceAccountJson("narrativ"));

        assertEquals("narrativ", service.getProjectId());
    }

    @Test
    void theFileWinsOverTheJson() throws Exception {
        Path file = tempDir.resolve("credentials.json");
        Files.writeString(file, serviceAccountJson("from-file"));

        FirebaseTokenService service = new FirebaseTokenService(file.toString(), serviceAccountJson("from-json"));

        assertEquals("from-file", service.getProjectId());
    }

    @Test
    void refusesToStartWithoutCredentials() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new FirebaseTokenService("", ""));

        assertTrue(e.getMessage().contains("FIREBASE_CREDENTIALS_FILE"));
    }

    @Test
    void refusesToStartWhenTheFileIsMissing() {
        String missing = tempDir.resolve("nope.json").toString();

        assertThrows(IllegalStateException.class, () -> new FirebaseTokenService(missing, ""));
    }

    @Test
    void refusesToStartWhenTheFileIsNotAServiceAccountKey() throws Exception {
        Path file = tempDir.resolve("credentials.json");
        Files.writeString(file, "{\"type\":\"authorized_user\",\"client_id\":\"x\",\"client_secret\":\"y\",\"refresh_token\":\"z\"}");

        assertThrows(IllegalStateException.class, () -> new FirebaseTokenService(file.toString(), ""));
    }

    // ------------------------------------------------------------ the access token

    /** A service whose credentials are a mock, so refreshing never talks to Google. */
    private FirebaseTokenService serviceWith(GoogleCredentials credentials) throws Exception {
        FirebaseTokenService service = new FirebaseTokenService("", serviceAccountJson("narrativ"));
        ReflectionTestUtils.setField(service, "credentials", credentials);
        return service;
    }

    private AccessToken tokenExpiringIn(String value, long millis) {
        return new AccessToken(value, new Date(System.currentTimeMillis() + millis));
    }

    @Test
    void initFetchesATokenAndKeepsItUntilItExpires() throws Exception {
        GoogleCredentials credentials = mock(GoogleCredentials.class);
        when(credentials.getAccessToken()).thenReturn(tokenExpiringIn("tok-1", 3_600_000));
        FirebaseTokenService service = serviceWith(credentials);

        service.init();

        assertEquals("tok-1", service.getAccessToken().block());
        assertEquals("tok-1", service.getAccessToken().block());
        // one refresh at start-up and none for the two reads: the token is still valid
        verify(credentials, times(1)).refresh();
    }

    @Test
    void anExpiredTokenIsRefreshedBeforeItIsHandedOut() throws Exception {
        GoogleCredentials credentials = mock(GoogleCredentials.class);
        when(credentials.getAccessToken())
                .thenReturn(tokenExpiringIn("old", -1_000))
                .thenReturn(tokenExpiringIn("fresh", 3_600_000));
        FirebaseTokenService service = serviceWith(credentials);
        service.init();

        assertEquals("fresh", service.getAccessToken().block());

        verify(credentials, times(2)).refresh();
    }

    @Test
    void aFailedRefreshAtStartUpStopsTheApplicationWithAClearMessage() throws Exception {
        GoogleCredentials credentials = mock(GoogleCredentials.class);
        doThrow(new IOException("google unreachable")).when(credentials).refresh();
        FirebaseTokenService service = serviceWith(credentials);

        RuntimeException error = assertThrows(RuntimeException.class, service::init);

        assertEquals("Failed to refresh Firebase access token", error.getMessage());
        assertTrue(error.getCause() instanceof IOException);
    }

    @Test
    void aFailedRefreshWhileSendingIsAnErrorOfThatCallNotAStaleToken() throws Exception {
        GoogleCredentials credentials = mock(GoogleCredentials.class);
        when(credentials.getAccessToken()).thenReturn(tokenExpiringIn("old", -1_000));
        FirebaseTokenService service = serviceWith(credentials);
        service.init();
        doThrow(new IOException("google unreachable")).when(credentials).refresh();

        assertThrows(RuntimeException.class, () -> service.getAccessToken().block());
    }

    @Test
    void refusesToStartWhenTheKeyHasNoProjectId() throws Exception {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new FirebaseTokenService("", serviceAccountJson("")));

        assertTrue(e.getMessage().contains("project_id"));
    }

    // a throw-away key: the test never talks to Google
    private static String serviceAccountJson(String projectId) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(pair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        return """
                {
                  "type": "service_account",
                  "project_id": "%s",
                  "private_key_id": "test-key-id",
                  "private_key": "%s",
                  "client_email": "test@%s.iam.gserviceaccount.com",
                  "client_id": "1",
                  "token_uri": "https://oauth2.googleapis.com/token"
                }
                """.formatted(projectId, pem.replace("\n", "\\n"), projectId);
    }
}
