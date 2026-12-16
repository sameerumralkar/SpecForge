package com.acme.customer.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The customer table. */
@Entity
@Table(name = "CUSTOMER")
public class CustomerEntity {

    @Id
    @Column(name = "CUST_ID", length = 12, nullable = false)
    private String customerId;

    @Column(name = "CUST_NAME", length = 140, nullable = false)
    private String customerName;

    @Column(name = "MOBILE_NO", length = 16)
    private String mobileNumber;

    @Column(name = "CREDIT_LIMIT", precision = 15, scale = 2)
    private BigDecimal creditLimit;

    @Column(name = "SEGMENT", length = 1)
    private String segmentCode;

    private UUID externalRef;

    private Instant createdAt;

    private int version;

    @OneToMany(mappedBy = "customer")
    private List<AccountEntity> accounts;
}
