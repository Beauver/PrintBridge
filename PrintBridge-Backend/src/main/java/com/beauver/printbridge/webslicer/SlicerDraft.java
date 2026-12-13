package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.modelfile.ModelFileType;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A model file a user opened on the Slicer page (#108) that doesn't belong to a request (yet).
 * Its bytes live on disk under the storage root; it is deleted after
 * {@link WebSlicerService#DRAFT_LIFETIME}.
 */
@Entity
@Table(name = "slicer_drafts")
public class SlicerDraft extends PanacheEntityBase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "owner_id", nullable = false)
    public long ownerId;

    @Column(name = "original_filename", nullable = false, length = 255)
    public String originalFilename;

    /** Path relative to the storage root. */
    @Column(name = "storage_path", nullable = false, length = 255, unique = true)
    public String storagePath;

    @Enumerated(EnumType.STRING)
    @Column(name = "file_type", nullable = false, length = 16)
    public ModelFileType fileType;

    @Column(name = "size_bytes", nullable = false)
    public long sizeBytes;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
