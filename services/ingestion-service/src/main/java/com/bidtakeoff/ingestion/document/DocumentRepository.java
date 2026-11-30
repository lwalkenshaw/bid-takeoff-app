package com.bidtakeoff.ingestion.document;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DocumentRepository extends JpaRepository<Document, String> {

    Optional<Document> findBySha256(String sha256);

    List<Document> findAllByOrderByUploadedAtDesc();
}
