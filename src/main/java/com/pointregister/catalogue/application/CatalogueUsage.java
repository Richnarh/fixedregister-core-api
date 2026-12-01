package com.pointregister.catalogue.application;

import java.util.List;
import java.util.UUID;

/**
 * What uses a category or a field, answered by the modules that hold the uses (the register and its history, saved
 * views, transfer mappings ...), so the catalogue can tell whether one may be deleted without knowing their tables.
 * Each counts within the caller's organisation, deleted and disposed records included: anything ever used stays.
 */
public interface CatalogueUsage {

    /** One kind of use: a stable code ({@code ASSETS}), how it reads ("12 assets") and how many. */
    record Use(String code, String label, long count) {
    }

    /** The uses of this category of the sector; kinds with none left out. */
    default List<Use> categoryUses(String sectorCode, UUID categoryId) {
        return List.of();
    }

    /** The uses of the sector's field with this key; kinds with none left out. */
    default List<Use> fieldUses(String sectorCode, String fieldKey) {
        return List.of();
    }
}
