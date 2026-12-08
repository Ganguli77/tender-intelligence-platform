package com.tender.intelligence.exception;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;


import java.util.HashMap;
import java.util.Map;

@ControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidationErrors(
            MethodArgumentNotValidException ex) {

        Map<String, String> errors = new HashMap<>();

        ex.getBindingResult()
                .getFieldErrors()
                .forEach(error ->
                        errors.put(
                                error.getField(),
                                error.getDefaultMessage()
                        )
                );

       ErrorResponse errorResponse =
        new ErrorResponse(
                400,
                "Validation failed",
                errors
        );

return ResponseEntity
        .badRequest()
        .body(errorResponse);
    }

    @ExceptionHandler(TenderNotFoundException.class)
    public ResponseEntity<?> handleTenderNotFound(
            TenderNotFoundException ex) {

        ErrorResponse errorResponse =
                new ErrorResponse(404, ex.getMessage());

        return ResponseEntity
                .status(404)
                .body(errorResponse);
    }

   
    
}