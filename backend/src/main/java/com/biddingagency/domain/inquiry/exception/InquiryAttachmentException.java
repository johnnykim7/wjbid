package com.biddingagency.domain.inquiry.exception;

public class InquiryAttachmentException extends RuntimeException {

    private final InquiryAttachmentError error;

    public InquiryAttachmentException(InquiryAttachmentError error) {
        super(error.message());
        this.error = error;
    }

    public InquiryAttachmentError getError() {
        return error;
    }
}
