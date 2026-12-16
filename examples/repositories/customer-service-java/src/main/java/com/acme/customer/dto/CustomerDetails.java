package com.acme.customer.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** A retail customer as the customer service returns it. */
public class CustomerDetails {

    /** The bank-wide customer number (CIF). */
    @NotBlank
    @Size(max = 12)
    @Pattern(regexp = "[0-9]{12}")
    private String customerId;

    /** Full name as on the identity document. */
    @NotBlank
    @Size(min = 1, max = 140)
    private String customerName;

    /** Mobile phone in E.164 format. */
    @JsonProperty("mobile_number")
    @Pattern(regexp = "\\+[1-9][0-9]{7,14}")
    private String mobileNumber;

    @Email
    @Size(max = 254)
    private String emailAddress;

    @Past
    private LocalDate dateOfBirth;

    @NotNull
    private CustomerStatus status = CustomerStatus.ACTIVE;

    @Valid
    private Address homeAddress;

    @Size(max = 5)
    private List<Address> otherAddresses;

    private CustomerDetails referredBy;

    public String getCustomerId() {
        return customerId;
    }
}
