package org.example.inventoryservice.repository;

import org.example.inventoryservice.entites.Product;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository  extends JpaRepository <Product,Long>{
}
