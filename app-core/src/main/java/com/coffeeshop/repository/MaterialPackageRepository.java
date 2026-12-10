package com.coffeeshop.repository;

import com.coffeeshop.entity.MaterialPackage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MaterialPackageRepository extends JpaRepository<MaterialPackage, Long> {
    List<MaterialPackage> findAllByOrderBySizeAsc();

    List<MaterialPackage> findByMaterialIdOrderBySizeAsc(Long materialId);

    boolean existsByMaterialIdAndNameIgnoreCase(Long materialId, String name);

    boolean existsByMaterialId(Long materialId);
}
