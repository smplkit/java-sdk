// SPDX-License-Identifier: MIT

package com.smplkit.internal;

import com.smplkit.errors.ApiErrorDetail;
import com.smplkit.errors.SmplError;
import com.smplkit.errors.NotFoundError;
import com.smplkit.errors.ConflictError;
import com.smplkit.errors.ConnectionError;
import com.smplkit.errors.TimeoutError;
import com.smplkit.errors.ValidationError;
import com.smplkit.errors.PaymentRequiredError;

import org.junit.jupiter.api.Test;

import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link ApiExceptionHandler} — JSON:API error parsing and exception mapping.
 */
class ApiExceptionHandlerTest {

    // -----------------------------------------------------------------------
    // Single-error 400 response
    // -----------------------------------------------------------------------

    @Test
    void singleError400_throwsValidationException_withDetailMessage() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "400",
                      "title": "Validation Error",
                      "detail": "The 'name' field is required.",
                      "source": {"pointer": "/data/attributes/name"}
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        assertInstanceOf(ValidationError.class, ex);
        assertEquals("The 'name' field is required.", ex.getMessage());
        assertEquals(400, ex.statusCode());
        assertEquals(Integer.valueOf(400), ex.getStatusCode());
        assertEquals(body, ex.responseBody());

        List<ApiErrorDetail> errors = ex.getErrors();
        assertEquals(1, errors.size());

        ApiErrorDetail error = errors.get(0);
        assertEquals("400", error.getStatus());
        assertEquals("Validation Error", error.getTitle());
        assertEquals("The 'name' field is required.", error.getDetail());
        assertNotNull(error.getSource());
        assertEquals("/data/attributes/name", error.getSource().getPointer());
        assertNull(error.getCode());
        assertNull(error.getMeta());

        // toString includes JSON
        String str = ex.toString();
        assertTrue(str.contains("ValidationError"));
        assertTrue(str.contains("The 'name' field is required."));
        assertTrue(str.contains("\"status\": \"400\""));
        assertTrue(str.contains("\"pointer\": \"/data/attributes/name\""));
    }

    // -----------------------------------------------------------------------
    // Multi-error 400 response
    // -----------------------------------------------------------------------

    @Test
    void multiError400_throwsValidationException_withCountSuffix() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "400",
                      "title": "Validation Error",
                      "detail": "The 'name' field is required.",
                      "source": {"pointer": "/data/attributes/name"}
                    },
                    {
                      "status": "400",
                      "title": "Validation Error",
                      "detail": "The 'id' field is required.",
                      "source": {"pointer": "/data/id"}
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        assertInstanceOf(ValidationError.class, ex);
        assertEquals("The 'name' field is required. (and 1 more error)", ex.getMessage());

        List<ApiErrorDetail> errors = ex.getErrors();
        assertEquals(2, errors.size());

        assertEquals("The 'name' field is required.", errors.get(0).getDetail());
        assertEquals("/data/attributes/name", errors.get(0).getSource().getPointer());
        assertEquals("The 'id' field is required.", errors.get(1).getDetail());
        assertEquals("/data/id", errors.get(1).getSource().getPointer());

        // toString shows all errors
        String str = ex.toString();
        assertTrue(str.contains("[0]"));
        assertTrue(str.contains("[1]"));
        assertTrue(str.contains("Errors:"));
    }

    // -----------------------------------------------------------------------
    // 404 response
    // -----------------------------------------------------------------------

    @Test
    void errorWithCodeAndMeta_extractsBothFields() {
        // Regression test: parseErrors must extract JSON:API ``code`` and
        // ``meta`` so callers can branch without string-matching the human
        // ``detail``. Before this fix, ``environment_unmanaged`` and the
        // associated ``{environment: "staging"}`` context were dropped.
        String body = """
                {
                  "errors": [
                    {
                      "status": "400",
                      "code": "environment_unmanaged",
                      "title": "Environment is unmanaged",
                      "detail": "Environment 'staging' is unmanaged.",
                      "meta": {
                        "environment": "staging",
                        "managed_count": 2,
                        "is_default": false,
                        "ratio": 0.5,
                        "long_value": 12345678901,
                        "nested": {"foo": "bar"},
                        "null_value": null
                      }
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);
        List<ApiErrorDetail> errors = ex.getErrors();
        assertEquals(1, errors.size());

        ApiErrorDetail error = errors.get(0);
        assertEquals("environment_unmanaged", error.getCode());
        assertEquals("environment_unmanaged", error.code());
        assertNotNull(error.getMeta());
        assertNotNull(error.meta());
        assertEquals("staging", error.getMeta().get("environment"));
        assertEquals(2, error.getMeta().get("managed_count"));
        assertEquals(false, error.getMeta().get("is_default"));
        assertEquals(0.5, error.getMeta().get("ratio"));
        assertEquals(12345678901L, error.getMeta().get("long_value"));
        // Nested objects are coerced to their string form (toString fallback)
        assertNotNull(error.getMeta().get("nested"));
        assertTrue(error.getMeta().containsKey("null_value"));
        assertNull(error.getMeta().get("null_value"));
    }

    @Test
    void errorWithoutMetaObject_returnsNullMeta() {
        // The meta extraction only fires when the meta node is an object.
        // A string-valued meta is malformed; the parser must ignore it
        // gracefully rather than throwing.
        String body = """
                {
                  "errors": [
                    {
                      "status": "400",
                      "code": "validation",
                      "title": "Bad",
                      "meta": "not-an-object"
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);
        ApiErrorDetail error = ex.getErrors().get(0);
        assertEquals("validation", error.getCode());
        assertNull(error.getMeta());
    }

    @Test
    void error404_throwsNotFoundException_withServerDetail() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "404",
                      "title": "Not Found",
                      "detail": "Config with id '123' does not exist."
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(404, body);

        assertInstanceOf(NotFoundError.class, ex);
        assertEquals("Config with id '123' does not exist.", ex.getMessage());
        assertEquals(404, ex.statusCode());

        List<ApiErrorDetail> errors = ex.getErrors();
        assertEquals(1, errors.size());
        assertEquals("Not Found", errors.get(0).getTitle());
        assertNull(errors.get(0).getSource());
    }

    // -----------------------------------------------------------------------
    // 409 response
    // -----------------------------------------------------------------------

    @Test
    void error409_throwsConflictException_withServerDetail() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "409",
                      "title": "Conflict",
                      "detail": "Cannot delete config with children."
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(409, body);

        assertInstanceOf(ConflictError.class, ex);
        assertEquals("Cannot delete config with children.", ex.getMessage());
        assertEquals(409, ex.statusCode());

        List<ApiErrorDetail> errors = ex.getErrors();
        assertEquals(1, errors.size());
        assertEquals("Conflict", errors.get(0).getTitle());
    }

    // -----------------------------------------------------------------------
    // Non-JSON 502 response
    // -----------------------------------------------------------------------

    @Test
    void nonJson502_throwsSmplError_withHttpStatus() {
        String body = "<html>Bad Gateway</html>";

        SmplError ex = ApiExceptionHandler.mapApiException(502, body);

        assertInstanceOf(SmplError.class, ex);
        assertFalse(ex instanceof ValidationError);
        assertFalse(ex instanceof NotFoundError);
        assertFalse(ex instanceof ConflictError);
        assertEquals("HTTP 502", ex.getMessage());
        assertEquals(502, ex.statusCode());
        assertTrue(ex.getErrors().isEmpty());

        // toString should not show error JSON
        String str = ex.toString();
        assertTrue(str.contains("SmplError"));
        assertTrue(str.contains("HTTP 502"));
    }

    // -----------------------------------------------------------------------
    // Edge cases
    // -----------------------------------------------------------------------

    @Test
    void nullBody_fallsBackToHttpStatus() {
        SmplError ex = ApiExceptionHandler.mapApiException(500, null);

        assertEquals("HTTP 500", ex.getMessage());
        assertTrue(ex.getErrors().isEmpty());
        assertEquals(500, ex.statusCode());
    }

    @Test
    void emptyBody_fallsBackToHttpStatus() {
        SmplError ex = ApiExceptionHandler.mapApiException(500, "");

        assertEquals("HTTP 500", ex.getMessage());
        assertTrue(ex.getErrors().isEmpty());
    }

    @Test
    void jsonWithoutErrors_fallsBackToHttpStatus() {
        String body = """
                {"message": "Something went wrong"}
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(500, body);

        assertEquals("HTTP 500", ex.getMessage());
        assertTrue(ex.getErrors().isEmpty());
    }

    @Test
    void errorWithNoDetailUsesTitle() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "400",
                      "title": "Bad Request"
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        assertEquals("Bad Request", ex.getMessage());
    }

    @Test
    void errorWithNoDetailOrTitleUsesStatus() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "400"
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        assertEquals("HTTP 400", ex.getMessage());
    }

    @Test
    void errorWithNoFields_usesDefaultMessage() {
        String body = """
                {
                  "errors": [
                    {}
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        assertEquals("An API error occurred", ex.getMessage());
    }

    @Test
    void error402_throwsPaymentRequiredError() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "402",
                      "detail": "Account plan does not include this feature."
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(402, body);

        assertInstanceOf(PaymentRequiredError.class, ex);
        assertEquals("Account plan does not include this feature.", ex.getMessage());
        assertEquals(402, ex.statusCode());
        assertEquals(1, ex.getErrors().size());
    }

    @Test
    void paymentRequiredError_twoArgConstructor() {
        PaymentRequiredError err = new PaymentRequiredError("needs plan", "{\"errors\":[]}");
        assertEquals("needs plan", err.getMessage());
        assertEquals(402, err.statusCode());
    }

    @Test
    void error422_throwsValidationException() {
        String body = """
                {
                  "errors": [
                    {
                      "status": "422",
                      "detail": "Invalid value"
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(422, body);

        assertInstanceOf(ValidationError.class, ex);
        assertEquals(422, ex.statusCode());
    }

    @Test
    void threeErrors_showsAndNMoreErrors() {
        String body = """
                {
                  "errors": [
                    {"detail": "Error one"},
                    {"detail": "Error two"},
                    {"detail": "Error three"}
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        assertEquals("Error one (and 2 more errors)", ex.getMessage());
        assertEquals(3, ex.getErrors().size());
    }

    @Test
    void sourceWithNullPointer() {
        String body = """
                {
                  "errors": [
                    {
                      "detail": "Some error",
                      "source": {}
                    }
                  ]
                }
                """;

        SmplError ex = ApiExceptionHandler.mapApiException(400, body);

        ApiErrorDetail error = ex.getErrors().get(0);
        assertNotNull(error.getSource());
        assertNull(error.getSource().getPointer());
        // Source with null pointer should still produce valid JSON
        assertTrue(error.toJson().contains("\"source\": {}"));
    }

    @Test
    void apiErrorToJson_allFields() {
        ApiErrorDetail.Source source = new ApiErrorDetail.Source("/data/id");
        ApiErrorDetail error = new ApiErrorDetail("400", "Bad Request", "Missing field", source);

        String json = error.toJson();

        assertTrue(json.contains("\"status\": \"400\""));
        assertTrue(json.contains("\"title\": \"Bad Request\""));
        assertTrue(json.contains("\"detail\": \"Missing field\""));
        assertTrue(json.contains("\"pointer\": \"/data/id\""));
    }

    @Test
    void apiErrorToJson_minimalFields() {
        ApiErrorDetail error = new ApiErrorDetail(null, null, "Only detail", null);

        String json = error.toJson();

        assertEquals("{\"detail\": \"Only detail\"}", json);
    }

    @Test
    void getStatusCode_returnsNullForZero() {
        SmplError ex = new SmplError("test", 0, null);
        assertNull(ex.getStatusCode());
    }

    @Test
    void getStatusCode_returnsValueForNonZero() {
        SmplError ex = new SmplError("test", 500, null);
        assertEquals(Integer.valueOf(500), ex.getStatusCode());
    }

    @Test
    void constructorWithNullErrors_defaultsToEmptyList() {
        SmplError ex = new SmplError("test", 500, null, (List<ApiErrorDetail>) null);
        assertTrue(ex.getErrors().isEmpty());
        assertEquals("test", ex.getMessage());
    }

    @Test
    void deriveMessage_nullList_returnsDefault() {
        assertEquals("An API error occurred", ApiExceptionHandler.deriveMessage(null));
    }

    @Test
    void deriveMessage_emptyList_returnsDefault() {
        assertEquals("An API error occurred", ApiExceptionHandler.deriveMessage(List.of()));
    }

    @Test
    void toString_noErrors_showsClassAndMessage() {
        SmplError ex = new SmplError("test message", 500, null);
        assertEquals("SmplError: test message", ex.toString());
    }

    // -----------------------------------------------------------------------
    // mapApiException(Exception) — network-error overload
    // -----------------------------------------------------------------------

    @Test
    void networkException_unknownHost_throwsConnectionException_withHostname() throws Exception {
        var unknownHost = new UnknownHostException("config.localhost");
        var ioEx = new java.io.IOException("connection failed", unknownHost);
        var wrapper = new RuntimeException(ioEx);

        SmplError ex = ApiExceptionHandler.mapApiException(wrapper);

        assertInstanceOf(ConnectionError.class, ex);
        assertTrue(ex.getMessage().contains("config.localhost"),
                "Expected hostname in message but got: " + ex.getMessage());
    }

    @Test
    void networkException_connectTimeout_throwsTimeoutException() throws Exception {
        var timeout = new HttpConnectTimeoutException("timed out");
        var wrapper = new RuntimeException(timeout);

        SmplError ex = ApiExceptionHandler.mapApiException(wrapper);

        assertInstanceOf(TimeoutError.class, ex);
        assertTrue(ex.getMessage().contains("timed out"),
                "Expected timeout message but got: " + ex.getMessage());
    }

    @Test
    void networkException_genericIoError_throwsConnectionException() {
        var ioEx = new java.io.IOException("connection refused");
        var wrapper = new RuntimeException(ioEx);

        SmplError ex = ApiExceptionHandler.mapApiException(wrapper);

        assertInstanceOf(ConnectionError.class, ex);
        assertTrue(ex.getMessage().contains("connection refused"),
                "Expected cause message but got: " + ex.getMessage());
    }

    @Test
    void networkException_noCause_throwsConnectionExceptionWithMessage() {
        var wrapper = new RuntimeException("some error");

        SmplError ex = ApiExceptionHandler.mapApiException(wrapper);

        assertInstanceOf(ConnectionError.class, ex);
        assertTrue(ex.getMessage().contains("some error"),
                "Expected exception message but got: " + ex.getMessage());
    }

    @Test
    void networkException_causeWithNullMessage_fallsBackToCauseToString() {
        // Cause present but with a null message -> the ternary on the cause-message
        // branch must fall back to cause.toString().
        var causeWithNoMessage = new IllegalStateException();
        var wrapper = new RuntimeException((String) null, causeWithNoMessage);

        SmplError ex = ApiExceptionHandler.mapApiException(wrapper);

        assertInstanceOf(ConnectionError.class, ex);
        assertTrue(ex.getMessage().contains("IllegalStateException"),
                "Expected cause.toString() fallback but got: " + ex.getMessage());
    }

    @Test
    void networkException_noCauseAndNullMessage_fallsBackToExceptionToString() {
        // No cause and a null message -> the no-cause ternary must fall back to
        // e.toString().
        var wrapper = new RuntimeException();

        SmplError ex = ApiExceptionHandler.mapApiException(wrapper);

        assertInstanceOf(ConnectionError.class, ex);
        assertTrue(ex.getMessage().contains("RuntimeException"),
                "Expected e.toString() fallback but got: " + ex.getMessage());
    }
}
