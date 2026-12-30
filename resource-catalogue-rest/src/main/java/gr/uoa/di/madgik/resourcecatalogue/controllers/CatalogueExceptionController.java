/*
 * Copyright 2017-2026 OpenAIRE AMKE & Athena Research and Innovation Center
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gr.uoa.di.madgik.resourcecatalogue.controllers;

import tools.jackson.databind.exc.InvalidFormatException;
import gr.uoa.di.madgik.catalogue.controller.GenericExceptionController;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.HashSet;
import java.util.Set;

@RestControllerAdvice
public class CatalogueExceptionController extends GenericExceptionController {

    public CatalogueExceptionController(ObjectProvider<Tracer> tracer) {
        super(tracer);
    }

    /**
     * Transforms unreadable request bodies to a {@link ProblemDetail} response.
     *
     * @param req http servlet request
     * @param ex  the thrown exception
     * @return {@link ProblemDetail}
     */
    @ExceptionHandler(value = HttpMessageNotReadableException.class, produces = MediaType.APPLICATION_JSON_VALUE)
    protected ResponseEntity<ProblemDetail> handleException(HttpServletRequest req, HttpMessageNotReadableException ex) {
        HttpStatusCode status = HttpStatus.INTERNAL_SERVER_ERROR;
        String message = ex.getMessage();

        InvalidFormatException invalidFormatException = findCause(ex, InvalidFormatException.class);
        if (invalidFormatException != null) {
            status = HttpStatus.BAD_REQUEST;
            String field = invalidFormatException.getPathReference();
            field = field.substring(field.indexOf("[")).replaceAll("\"", "");
            message = "Field %s: %s".formatted(field, invalidFormatException.getOriginalMessage());
        }

        reportException(req, ex, status);
        ProblemDetail problemDetail = buildProblemDetail(req, status, message);
        return ResponseEntity
                .status(status)
                .body(problemDetail);
    }

    /**
     * Transforms a request parameter or path variable that can't be converted to its type to a {@link ProblemDetail}
     * response. The exception's own message is not used, because it contains Java type names.
     *
     * @param req http servlet request
     * @param ex  the thrown exception
     * @return {@link ProblemDetail}
     */
    @ExceptionHandler(value = MethodArgumentTypeMismatchException.class, produces = MediaType.APPLICATION_JSON_VALUE)
    protected ResponseEntity<ProblemDetail> handleTypeMismatch(HttpServletRequest req, MethodArgumentTypeMismatchException ex) {
        HttpStatus status = HttpStatus.BAD_REQUEST;
        reportException(req, ex, status);
        return ResponseEntity
                .status(status)
                .body(buildProblemDetail(req, status, "Invalid value for parameter '%s'".formatted(ex.getName())));
    }

    /**
     * Traverses the cause chain of a given {@link Throwable} to find the first occurrence
     * of a specific exception type.
     *
     * @param <T>        the type of the exception to search for
     * @param ex         the root exception to inspect; may be null
     * @param targetType the class object of the exception type to find
     * @return the first exception in the cause chain that is an instance of {@code targetType},
     * or {@code null} if none is found
     */
    private static <T extends Throwable> T findCause(Throwable ex, Class<T> targetType) {
        Set<Throwable> visited = new HashSet<>();
        while (ex != null && visited.add(ex)) {
            if (targetType.isInstance(ex)) {
                return targetType.cast(ex);
            }
            ex = ex.getCause();
        }
        return null;
    }
}
