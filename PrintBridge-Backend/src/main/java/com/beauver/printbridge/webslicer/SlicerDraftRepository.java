package com.beauver.printbridge.webslicer;

import io.quarkus.hibernate.orm.panache.PanacheRepository;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@ApplicationScoped
public class SlicerDraftRepository implements PanacheRepository<SlicerDraft> {

    /** One user's drafts, newest first. */
    public List<SlicerDraft> listOwnNewestFirst(long ownerId) {
        return find("ownerId = ?1 order by createdAt desc, id desc", ownerId).list();
    }

    public long countOwn(long ownerId) {
        return count("ownerId", ownerId);
    }

    public Optional<SlicerDraft> findOwn(long id, long ownerId) {
        return find("id = ?1 and ownerId = ?2", id, ownerId).firstResultOptional();
    }

    /** Drafts uploaded before {@code cutoff}. */
    public List<SlicerDraft> listCreatedBefore(Instant cutoff) {
        return find("createdAt < ?1", cutoff).list();
    }
}
