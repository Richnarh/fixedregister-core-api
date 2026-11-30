package com.pointregister.catalogue.application;

import com.pointregister.catalogue.domain.FieldType;

import java.util.Collection;
import java.util.Map;

/**
 * How many records use options of a choice field. The asset module answers it, so the catalogue refuses to remove an
 * option that assets still hold (409 {@code OPTION_IN_USE}) without knowing the asset tables.
 */
public interface FieldUsage {

    /** For each of these options of the sector's field, how many records (not disposed of) hold it; options in no use left out. */
    Map<String, Long> optionUses(String sectorCode, String fieldKey, FieldType type, Collection<String> options);
}
