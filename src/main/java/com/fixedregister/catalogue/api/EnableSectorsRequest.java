package com.fixedregister.catalogue.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/** The sector codes to enable, e.g. {@code ["EDUCATION", "GENERAL_BUSINESS"]}. */
public record EnableSectorsRequest(@NotEmpty @Size(max = 10) List<@NotBlank @Size(max = 40) String> sectorCodes) {
}
