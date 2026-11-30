package com.bidtakeoff.ingestion.document;

import java.io.IOException;
import java.util.List;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/ingestion/documents")
class DocumentController {

    private final DocumentService documents;

    DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    /** 202: the file is stored, and reading it (OCR included) carries on in the background. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DocumentViews.Summary> upload(@RequestPart("file") MultipartFile file, Authentication authentication)
            throws IOException {
        DocumentViews.Summary summary = documents.upload(file.getOriginalFilename(), file.getBytes(), authentication.getName());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(summary);
    }

    @GetMapping
    List<DocumentViews.Summary> list() {
        return documents.list();
    }

    @GetMapping("/{id}")
    DocumentViews.Detail get(@PathVariable String id) {
        return documents.get(id);
    }

    @GetMapping(value = "/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    Resource pdf(@PathVariable String id) {
        return new FileSystemResource(documents.pdf(id));
    }

    @GetMapping(value = "/{id}/pages/{page}/image", produces = MediaType.IMAGE_PNG_VALUE)
    Resource pageImage(@PathVariable String id, @PathVariable int page) {
        return new FileSystemResource(documents.pageImage(id, page));
    }
}
