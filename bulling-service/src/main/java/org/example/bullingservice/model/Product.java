package org.example.bullingservice.model;

import lombok.*;

@Getter
@Setter
public class Product {
    private Long id;
    private String name;
    private double price;
    private int quantity;
}
