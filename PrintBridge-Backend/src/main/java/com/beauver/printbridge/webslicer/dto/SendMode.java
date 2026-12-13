package com.beauver.printbridge.webslicer.dto;

/** What sending a request file's edited project does with the request (#111). */
public enum SendMode {
    /** The project becomes another file of the request, quantity 1. */
    ADD_FILE,
    /** The project takes the edited file's place and quantity; the edited file is removed. */
    REPLACE_FILE
}
