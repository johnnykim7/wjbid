package com.biddingagency.domain.samkey.service;

import com.biddingagency.domain.samkey.entity.SamApiKey;
import com.biddingagency.domain.samkey.repository.SamApiKeyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * SAM.gov 를 부르는 곳이 부를 때마다 지금 키를 읽는다. 교체가 서버를 다시 띄우지 않고 바로 먹게 하려는 것이다 (BID-OPP-012).
 * 키 확인에 SAM.gov 호출을 쓰는 SamApiKeyService 와 따로 둔 것은 서로를 부르는 고리를 만들지 않기 위해서다.
 */
@Component
@RequiredArgsConstructor
public class SamKeyProvider {

    private final SamApiKeyRepository repository;

    @Transactional(readOnly = true)
    public Optional<String> currentKey() {
        return repository.findFirstByOrderByRegisteredAtDesc().map(SamApiKey::getApiKey);
    }
}
