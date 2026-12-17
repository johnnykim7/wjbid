package com.biddingagency.domain.proposal;

import java.util.List;

public class FormInputException extends RuntimeException {

    private final FormInputError error;
    private final List<String> keys;

    public FormInputException(FormInputError error, List<String> keys) {
        super(error.message());
        this.error = error;
        this.keys = List.copyOf(keys);
    }

    public FormInputError getError() {
        return error;
    }

    /** 걸린 칸의 열쇠 */
    public List<String> getKeys() {
        return keys;
    }
}
