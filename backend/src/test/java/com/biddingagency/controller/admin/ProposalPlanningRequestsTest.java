package com.biddingagency.controller.admin;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** TC-DOC-389: 목차 확정 메모는 1000자까지다. 넘으면 요청 검사에서 400 으로 막혀 확정까지 가지 않는다 (CR-172, BID-DOC-011) */
class ProposalPlanningRequestsTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @Test
    @DisplayName("TC-DOC-389 확정_메모1000자초과_400")
    void 확정_메모1000자초과_검증오류() {
        var request = new ProposalPlanningAdminController.ConfirmRequest("가".repeat(1001));

        assertThat(validator.validate(request)).extracting(v -> v.getPropertyPath().toString()).containsExactly("note");
    }

    @Test
    @DisplayName("TC-DOC-389 확정_메모1000자_통과")
    void 확정_메모1000자_통과() {
        var request = new ProposalPlanningAdminController.ConfirmRequest("가".repeat(1000));

        assertThat(validator.validate(request)).isEmpty();
    }
}
