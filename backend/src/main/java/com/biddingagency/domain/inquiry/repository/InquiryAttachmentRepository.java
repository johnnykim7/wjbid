package com.biddingagency.domain.inquiry.repository;

import com.biddingagency.domain.inquiry.entity.InquiryAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InquiryAttachmentRepository extends JpaRepository<InquiryAttachment, UUID> {

    List<InquiryAttachment> findByInquiryIdOrderByCreatedAtAsc(UUID inquiryId);

    Optional<InquiryAttachment> findByIdAndInquiryId(UUID id, UUID inquiryId);
}
