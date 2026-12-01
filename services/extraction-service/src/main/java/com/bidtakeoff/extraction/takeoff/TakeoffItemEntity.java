package com.bidtakeoff.extraction.takeoff;

import com.bidtakeoff.extraction.model.ExtractedItem;
import com.bidtakeoff.extraction.model.ItemStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A line item under review. The source quote and model confidence are the model's record and never edited. */
@Entity
@Table(name = "takeoff_item")
public class TakeoffItemEntity {

    @Id
    private String id;

    @Column(name = "document_id", nullable = false)
    private String documentId;

    @Column(nullable = false)
    private int position;

    @Column(name = "item_ref")
    private String itemRef;

    @Column(name = "spec_section", nullable = false)
    private String specSection;

    @Column(nullable = false)
    private String description;

    @Column(nullable = false)
    private String material;

    private Integer gauge;

    private String finish;

    @Column(nullable = false)
    private double quantity;

    @Column(nullable = false)
    private String unit;

    @Column(nullable = false)
    private boolean alternate;

    @Column(name = "source_page", nullable = false)
    private int sourcePage;

    @Column(name = "source_quote", nullable = false, columnDefinition = "text")
    private String sourceQuote;

    @Column(name = "model_confidence", nullable = false)
    private double modelConfidence;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ItemStatus status;

    @Column(name = "flags_json", nullable = false, columnDefinition = "text")
    private String flagsJson;

    @Column(name = "edits_json", nullable = false, columnDefinition = "text")
    private String editsJson = "[]";

    @Version
    private Long version;

    protected TakeoffItemEntity() {
        // for JPA
    }

    public TakeoffItemEntity(String id, String documentId, int position, ExtractedItem item, ItemStatus status, String flagsJson) {
        this.id = id;
        this.documentId = documentId;
        this.position = position;
        this.itemRef = item.itemRef();
        this.specSection = item.specSection();
        this.description = item.description();
        this.material = item.material();
        this.gauge = item.gauge();
        this.finish = item.finish();
        this.quantity = item.quantity();
        this.unit = item.unit();
        this.alternate = item.isAlternate();
        this.sourcePage = item.sourcePage();
        this.sourceQuote = item.sourceQuote();
        this.modelConfidence = item.modelConfidence();
        this.status = status;
        this.flagsJson = flagsJson;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    public void setFlagsJson(String flagsJson) {
        this.flagsJson = flagsJson;
    }

    /** The item as it stands now, edits included, in the shape the checks take. */
    public ExtractedItem toExtracted() {
        return new ExtractedItem(itemRef, specSection, description, material, gauge, finish, quantity, unit, alternate,
                sourcePage, sourceQuote, modelConfidence);
    }

    public String getId() {
        return id;
    }

    public String getDocumentId() {
        return documentId;
    }

    public int getPosition() {
        return position;
    }

    public String getItemRef() {
        return itemRef;
    }

    public String getSpecSection() {
        return specSection;
    }

    public void setSpecSection(String specSection) {
        this.specSection = specSection;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getMaterial() {
        return material;
    }

    public void setMaterial(String material) {
        this.material = material;
    }

    public Integer getGauge() {
        return gauge;
    }

    public void setGauge(Integer gauge) {
        this.gauge = gauge;
    }

    public String getFinish() {
        return finish;
    }

    public void setFinish(String finish) {
        this.finish = finish;
    }

    public double getQuantity() {
        return quantity;
    }

    public void setQuantity(double quantity) {
        this.quantity = quantity;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public boolean isAlternate() {
        return alternate;
    }

    public void setAlternate(boolean alternate) {
        this.alternate = alternate;
    }

    public int getSourcePage() {
        return sourcePage;
    }

    public String getSourceQuote() {
        return sourceQuote;
    }

    public double getModelConfidence() {
        return modelConfidence;
    }

    public ItemStatus getStatus() {
        return status;
    }

    public void setStatus(ItemStatus status) {
        this.status = status;
    }

    public String getFlagsJson() {
        return flagsJson;
    }

    public String getEditsJson() {
        return editsJson;
    }

    public void setEditsJson(String editsJson) {
        this.editsJson = editsJson;
    }
}
