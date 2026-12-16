package com.acme.customer.web;

import com.acme.customer.dto.CustomerDetails;
import com.acme.customer.service.CustomerService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/customers")
public class CustomerController {
    private final CustomerService service;

    public CustomerController(CustomerService service) {
        this.service = service;
    }

    @GetMapping("/{customerId}")
    public CustomerDetails get(@PathVariable String customerId) {
        return service.find(customerId);
    }
}
