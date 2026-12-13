package com.beauver.printbridge.modelfile.project;

/** The layout doesn't fit the model: an object that isn't in it, or one placed twice. */
public class InvalidLayoutException extends RuntimeException {

    public InvalidLayoutException(String message) {
        super(message);
    }
}
