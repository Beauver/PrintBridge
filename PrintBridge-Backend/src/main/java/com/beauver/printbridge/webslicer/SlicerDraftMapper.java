package com.beauver.printbridge.webslicer;

import com.beauver.printbridge.webslicer.dto.SlicerDraftDto;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class SlicerDraftMapper {

    public SlicerDraftDto toDto(SlicerDraft draft) {
        return new SlicerDraftDto(draft.id, draft.originalFilename, draft.sizeBytes, draft.createdAt,
                draft.createdAt.plus(WebSlicerService.DRAFT_LIFETIME));
    }
}
