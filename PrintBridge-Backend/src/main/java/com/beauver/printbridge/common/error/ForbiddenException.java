package com.beauver.printbridge.common.error;

/** The caller is known but may not use this (e.g. a feature the admin hasn't opened to users). Maps to 403. */
public class ForbiddenException extends DomainException {
    public ForbiddenException(String message) {
        super(message);
    }
}
