package com.acme.customer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CreateCustomerRequest {
    @NotBlank
    @Size(max = 140)
    private String customerName;
    private String mobileNumber;
    private String emailAddress;
    private Address homeAddress;
}
