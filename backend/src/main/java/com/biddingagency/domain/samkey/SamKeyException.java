package com.biddingagency.domain.samkey;

public class SamKeyException extends RuntimeException {

    private final SamKeyError error;

    public SamKeyException(SamKeyError error) {
        super(error.message());
        this.error = error;
    }

    public SamKeyError getError() {
        return error;
    }
}
