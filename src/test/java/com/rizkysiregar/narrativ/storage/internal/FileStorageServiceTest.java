package com.rizkysiregar.narrativ.storage.internal;

import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.storage.ImageObject;
import com.rizkysiregar.narrativ.storage.ObjectStat;
import com.rizkysiregar.narrativ.storage.internal.FileStorageServiceImpl;
import io.minio.*;
import io.minio.errors.ErrorResponseException;
import io.minio.credentials.Credentials;
import io.minio.messages.ErrorResponse;
import com.rizkysiregar.narrativ.storage.PresignedUploadForm;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class FileStorageServiceTest {

    @Mock
    private MinioClient minioClient;

    private FileStorageServiceImpl fileStorageService;

    private static final String TEST_BUCKET = "test-bucket";

    @BeforeEach
    void setup() {
        fileStorageService = new FileStorageServiceImpl(minioClient, TEST_BUCKET, "https://storage.example.com/");
    }


    @Test
    void getPresignUrl_Success() throws Exception {
        // Arrange
        when(minioClient.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class)))
                .thenReturn("http://localhost:9000/test-bucket/u1/POST/x.png");

        // Act
        String url = fileStorageService.getPresignUrl("u1/POST/x.png");

        // Assert
        assertEquals("http://localhost:9000/test-bucket/u1/POST/x.png", url);
        verify(minioClient, times(1)).getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class));
    }

    @Test
    void getPresignUploadUrl_Success() throws Exception {
        // Arrange
        when(minioClient.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class)))
                .thenReturn("http://localhost:9000/test-bucket/u1/POST_FEED/x.mp4");

        // Act
        String url = fileStorageService.getPresignUploadUrl("u1/POST_FEED/x.mp4", "video/mp4");

        // Assert
        assertEquals("http://localhost:9000/test-bucket/u1/POST_FEED/x.mp4", url);
        verify(minioClient, times(1)).getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class));
    }

    @Test
    void getPresignUploadForm_pinsKeyTypeAndMaximumSize() throws Exception {
        when(minioClient.getPresignedPostFormData(any(PostPolicy.class)))
                .thenReturn(Map.of("policy", "p", "x-amz-signature", "s"));
        ArgumentCaptor<PostPolicy> policy = ArgumentCaptor.forClass(PostPolicy.class);

        PresignedUploadForm form = fileStorageService.getPresignUploadForm("u1/POST_FEED/a.jpg", "image/jpeg", 5_242_880L);

        assertEquals("https://storage.example.com/test-bucket", form.url());
        assertEquals("u1/POST_FEED/a.jpg", form.fields().get("key"));
        assertEquals("image/jpeg", form.fields().get("Content-Type"));
        assertEquals("s", form.fields().get("x-amz-signature"));

        // the conditions storage enforces, read back from the signed policy document
        verify(minioClient).getPresignedPostFormData(policy.capture());
        String document = new String(Base64.getDecoder().decode(policy.getValue()
                .formData(new Credentials("ak", "sk", null, null), "us-east-1").get("policy")));
        assertTrue(document.contains("[\"content-length-range\",1,5242880]"), document);
        assertTrue(document.contains("\"$key\",\"u1/POST_FEED/a.jpg\""), document);
        assertTrue(document.contains("\"$Content-Type\",\"image/jpeg\""), document);
    }

    @Test
    void statObject_Success() throws Exception {
        // Arrange
        String objectName = "u1/POST_FEED/x.mp4";
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(1024L);
        when(stat.contentType()).thenReturn("video/mp4");
        when(minioClient.statObject(any(StatObjectArgs.class))).thenReturn(stat);

        // Act
        ObjectStat result = fileStorageService.statObject(objectName);

        // Assert
        assertNotNull(result);
        assertEquals(1024L, result.getSize());
        assertEquals("video/mp4", result.getContentType());
        verify(minioClient, times(1)).statObject(any(StatObjectArgs.class));
    }

    @Test
    void statObject_NotFound_ThrowsBusinessException() throws Exception {
        // Arrange
        ErrorResponse errorResponse = new ErrorResponse("NoSuchKey", "The specified key does not exist.",
                TEST_BUCKET, "u1/POST_FEED/x.mp4", "/" + TEST_BUCKET + "/u1/POST_FEED/x.mp4", "req", "host");
        when(minioClient.statObject(any(StatObjectArgs.class)))
                .thenThrow(new ErrorResponseException(errorResponse, null, null));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class,
                () -> fileStorageService.statObject("u1/POST_FEED/x.mp4"));
        assertEquals(GlobalMessage.NOT_FOUND.getMessage(), ex.getMessage());
    }

    @Test
    void getObject_Success() throws Exception {
        // Arrange
        String objectName = "u1/POST/x.png";
        long expectedSize = 10L;
        String expectedContentType = "image/png";

        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(expectedSize);
        when(stat.contentType()).thenReturn(expectedContentType);
        when(minioClient.statObject(any(StatObjectArgs.class))).thenReturn(stat);

        GetObjectResponse responseStream = mock(GetObjectResponse.class);
        when(minioClient.getObject(any(GetObjectArgs.class))).thenReturn(responseStream);

        // Act
        ImageObject result = fileStorageService.getObject(objectName, TEST_BUCKET);

        // Assert
        assertNotNull(result);
        assertSame(responseStream, result.getStream());
        assertEquals(expectedSize, result.getSize());
        assertEquals(org.springframework.http.MediaType.parseMediaType(expectedContentType), result.getContentType());

        verify(minioClient, times(1)).statObject(any(StatObjectArgs.class));
        verify(minioClient, times(1)).getObject(any(GetObjectArgs.class));
    }

    // ------------------------------------------------------------- stat failures

    private void assertInternalError(Runnable action) {
        BusinessException ex = assertThrows(BusinessException.class, action::run);
        assertEquals(GlobalMessage.INTERNAL_ERROR.getMessage(), ex.getMessage());
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, ex.getHttpStatus());
    }

    @Test
    void statObject_aMissingBucketOrObjectCodeIsAlsoNotFound() throws Exception {
        for (String code : new String[]{"NoSuchBucket", "NoSuchObject"}) {
            ErrorResponse errorResponse = new ErrorResponse(code, "gone", TEST_BUCKET, "k", "/k", "req", "host");
            when(minioClient.statObject(any(StatObjectArgs.class)))
                    .thenThrow(new ErrorResponseException(errorResponse, null, null));

            BusinessException ex = assertThrows(BusinessException.class, () -> fileStorageService.statObject("k"));

            assertEquals(HttpStatus.NOT_FOUND, ex.getHttpStatus(), code);
        }
    }

    @Test
    void statObject_anyOtherStorageErrorIsAnInternalErrorNotANotFound() throws Exception {
        ErrorResponse errorResponse = new ErrorResponse("AccessDenied", "no", TEST_BUCKET, "k", "/k", "req", "host");
        okhttp3.Response response = mock(okhttp3.Response.class);
        when(response.header("x-amz-request-id")).thenReturn("req-1");
        when(response.header("cf-ray")).thenReturn("ray-1");
        when(minioClient.statObject(any(StatObjectArgs.class)))
                .thenThrow(new ErrorResponseException(errorResponse, response, null));

        assertInternalError(() -> fileStorageService.statObject("k"));
    }

    @Test
    void statObject_aStorageErrorWithoutACodeIsStillAnInternalError() throws Exception {
        ErrorResponse errorResponse = new ErrorResponse(null, "unknown", TEST_BUCKET, "k", "/k", "req", "host");
        when(minioClient.statObject(any(StatObjectArgs.class)))
                .thenThrow(new ErrorResponseException(errorResponse, null, null));

        assertInternalError(() -> fileStorageService.statObject("k"));
    }

    @Test
    void statObject_aConnectionFailureIsAnInternalError() throws Exception {
        when(minioClient.statObject(any(StatObjectArgs.class))).thenThrow(new java.io.IOException("connection reset"));

        assertInternalError(() -> fileStorageService.statObject("k"));
    }

    @Test
    void getObject_aFailureIsAnInternalError() throws Exception {
        when(minioClient.statObject(any(StatObjectArgs.class))).thenThrow(new java.io.IOException("connection reset"));

        assertInternalError(() -> fileStorageService.getObject("k", TEST_BUCKET));
        verify(minioClient, never()).getObject(any(GetObjectArgs.class));
    }

    // ---------------------------------------------------------------- upload, list, delete

    @Test
    void uploadObject_putsTheStreamInTheBucketWithItsContentTypeAndReturnsTheKey() throws Exception {
        ArgumentCaptor<PutObjectArgs> args = ArgumentCaptor.forClass(PutObjectArgs.class);

        String key = fileStorageService.uploadObject("u1/a.png", new ByteArrayInputStream(new byte[3]), 3, "image/png");

        assertEquals("u1/a.png", key);
        verify(minioClient).putObject(args.capture());
        assertEquals(TEST_BUCKET, args.getValue().bucket());
        assertEquals("u1/a.png", args.getValue().object());
        assertEquals("image/png", args.getValue().contentType());
    }

    private Result<io.minio.messages.Item> result(String name, boolean dir, java.time.ZonedDateTime modified) {
        io.minio.messages.Item item = mock(io.minio.messages.Item.class);
        lenient().when(item.objectName()).thenReturn(name);
        lenient().when(item.isDir()).thenReturn(dir);
        lenient().when(item.lastModified()).thenReturn(modified);
        return new Result<>(item);
    }

    @Test
    void listObjects_returnsTheFilesWithTheirTimestampAndSkipsFoldersAndEntriesWithoutOne() {
        java.time.ZonedDateTime modified = java.time.ZonedDateTime.parse("2026-11-29T10:00:00Z");
        // the results are built first: a mock cannot be created while another call is being stubbed
        java.util.List<Result<io.minio.messages.Item>> results = java.util.List.of(
                result("u1/a.png", false, modified),
                result("u1/folder/", true, modified),
                result("u1/b.png", false, null));
        when(minioClient.listObjects(any(ListObjectsArgs.class))).thenReturn(results);

        java.util.List<com.rizkysiregar.narrativ.storage.StoredObject> listed =
                fileStorageService.listObjects("u1/").toList();

        assertEquals(1, listed.size());
        assertEquals("u1/a.png", listed.get(0).key());
        assertEquals(modified.toInstant(), listed.get(0).lastModified());
        ArgumentCaptor<ListObjectsArgs> args = ArgumentCaptor.forClass(ListObjectsArgs.class);
        verify(minioClient).listObjects(args.capture());
        assertEquals("u1/", args.getValue().prefix());
        assertTrue(args.getValue().recursive());
    }

    @Test
    void listObjects_anEntryThatCannotBeReadFailsLoudlyInsteadOfBeingSkipped() {
        // a silently skipped entry would look like an orphan-free bucket to the cleanup that uses this list
        java.util.List<Result<io.minio.messages.Item>> results =
                java.util.List.of(new Result<io.minio.messages.Item>(new java.io.IOException("broken")));
        when(minioClient.listObjects(any(ListObjectsArgs.class))).thenReturn(results);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> fileStorageService.listObjects("u1/").toList());

        assertTrue(ex.getMessage().contains("u1/"));
    }

    @Test
    void deleteObject_removesTheKeyFromTheBucket() throws Exception {
        ArgumentCaptor<RemoveObjectArgs> args = ArgumentCaptor.forClass(RemoveObjectArgs.class);

        fileStorageService.deleteObject("u1/a.png");

        verify(minioClient).removeObject(args.capture());
        assertEquals(TEST_BUCKET, args.getValue().bucket());
        assertEquals("u1/a.png", args.getValue().object());
    }

    @Test
    void deleteObject_aFailureIsLoggedAndNotThrownSoOneBadFileDoesNotStopACleanup() throws Exception {
        doThrow(new java.io.IOException("storage down")).when(minioClient).removeObject(any(RemoveObjectArgs.class));

        assertDoesNotThrow(() -> fileStorageService.deleteObject("u1/a.png"));
    }
}
