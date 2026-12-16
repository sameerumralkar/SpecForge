package com.acme.customer.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "ACCOUNT")
public class AccountEntity {

    @Id
    @Column(name = "ACCT_NO", length = 16)
    private String accountNumber;

    @Column(name = "CCY", length = 3)
    private String currency;

    @Column(name = "BALANCE", precision = 18, scale = 2)
    private BigDecimal balance;

    @ManyToOne
    @JoinColumn(name = "CUST_ID")
    private CustomerEntity customer;
}
