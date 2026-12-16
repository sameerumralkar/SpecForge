package com.acme.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * A postal address.
 *
 * @param line1 first address line
 * @param postalCode postal or ZIP code
 */
public record Address(
        @NotBlank @Size(max = 100) String line1,
        @Size(max = 100) String line2,
        @NotBlank @Size(max = 60) String city,
        @NotBlank @Size(max = 10) String postalCode,
        @NotBlank @Size(min = 2, max = 2) String countryCode) {
}
