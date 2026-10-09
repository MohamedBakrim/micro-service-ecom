package com.example.customerservice.dto;

import lombok.Data;

/**
 * Plain DTO mirroring the {@code Customer} entity payload.
 * Deliberately NOT a JPA entity — mapping is done by {@code CustomerMapper}.
 */
@Data
public class CustomerDto {
    private Long id;
    private String firstName;
    private String lastName;
    private String email;
    private String phone;

}
