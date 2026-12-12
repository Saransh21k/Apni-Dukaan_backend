package com.apni.dukaan.exception;

public class OrderCancellationNotAllowedException extends RuntimeException {

    public OrderCancellationNotAllowedException(String message) {
        super(message);
    }
}
