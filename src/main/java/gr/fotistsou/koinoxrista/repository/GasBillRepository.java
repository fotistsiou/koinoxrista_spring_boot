package gr.fotistsou.koinoxrista.repository;

import gr.fotistsou.koinoxrista.entity.GasBill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface GasBillRepository extends JpaRepository<GasBill, Long> {

    // The latest gas bill of a category; its readings are the "previous" ones for the next bill
    Optional<GasBill> findFirstByCategoryIdOrderByBillDateDescIdDesc(Long categoryId);
}