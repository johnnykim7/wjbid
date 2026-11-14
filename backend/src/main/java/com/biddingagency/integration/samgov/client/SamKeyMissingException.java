package com.biddingagency.integration.samgov.client;

/**
 * 등록된 SAM 키가 없어 SAM.gov 를 부르지 않았다 (BIZ-143).
 */
public class SamKeyMissingException extends RuntimeException {

    public SamKeyMissingException() {
        super("SAM key is not registered");
    }
}
