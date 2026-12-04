package com.buildassist.exception;

public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Helytelen felhasználónév vagy jelszó.");
    }
}
