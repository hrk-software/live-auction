package dev.liveauction.app.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

/** An error the client may see. Spring writes it as RFC 9457 problem+json. */
public class ApiException extends ErrorResponseException {

    public ApiException(HttpStatus status, String code, String detail) {
        super(status);
        getBody().setDetail(detail);
        getBody().setProperty("code", code);
    }

    /** Adds one more field to the JSON. */
    public ApiException with(String property, Object value) {
        getBody().setProperty(property, value);
        return this;
    }

    public ApiException withHeader(String name, String value) {
        getHeaders().set(name, value);
        return this;
    }
}
