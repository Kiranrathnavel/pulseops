package io.pulseops.incident.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "incident_annotations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IncidentAnnotationEntity {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "incident_id", nullable = false)
    private IncidentEntity incident;

    @Column(name = "author", nullable = false, length = 128)
    private String author;

    @Column(name = "note", nullable = false, columnDefinition = "text")
    private String note;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public static IncidentAnnotationEntity create(IncidentEntity incident, String author, String note, Instant now) {
        IncidentAnnotationEntity annotation = new IncidentAnnotationEntity();
        annotation.id = UUID.randomUUID();
        annotation.incident = incident;
        annotation.author = (author == null || author.isBlank()) ? "operator" : author.trim();
        annotation.note = note.trim();
        annotation.createdAt = now;
        return annotation;
    }
}
