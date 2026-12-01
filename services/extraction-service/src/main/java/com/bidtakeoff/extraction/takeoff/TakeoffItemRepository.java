package com.bidtakeoff.extraction.takeoff;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TakeoffItemRepository extends JpaRepository<TakeoffItemEntity, String> {

    List<TakeoffItemEntity> findByDocumentIdOrderByPosition(String documentId);

    void deleteByDocumentId(String documentId);
}
