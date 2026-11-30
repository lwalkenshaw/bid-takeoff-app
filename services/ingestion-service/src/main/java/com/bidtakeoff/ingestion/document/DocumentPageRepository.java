package com.bidtakeoff.ingestion.document;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentPageRepository extends JpaRepository<DocumentPage, Long> {

    List<DocumentPage> findByDocumentIdOrderByPageNumber(String documentId);

    void deleteByDocumentId(String documentId);
}
