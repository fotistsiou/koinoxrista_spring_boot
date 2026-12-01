package gr.fotistsou.koinoxrista.repository;

import gr.fotistsou.koinoxrista.entity.Debt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DebtRepository extends JpaRepository<Debt, Long> {
    @Query("""
        select d from Debt d
        join fetch d.bill b
        join fetch b.category
        join fetch d.apartment a
        order by b.billDate desc, b.id desc, a.id
        """)
    List<Debt> findAllWithBillAndApartment();

    @Query("""
        select d from Debt d
        join fetch d.bill b
        join fetch b.category
        where d.apartment.id = :apartmentId
        order by b.billDate desc, b.id desc
        """)
    List<Debt> findByApartmentIdWithBill(@Param("apartmentId") Long apartmentId);

    @Modifying
    @Query("delete from Debt d where d.bill.id = :billId")
    int deleteByBillId(@Param("billId") Long billId);
}
