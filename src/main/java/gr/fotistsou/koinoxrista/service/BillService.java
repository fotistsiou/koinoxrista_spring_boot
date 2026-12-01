package gr.fotistsou.koinoxrista.service;

import gr.fotistsou.koinoxrista.entity.*;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.BillRepository;
import gr.fotistsou.koinoxrista.repository.CategoryRepository;
import gr.fotistsou.koinoxrista.repository.DebtRepository;
import gr.fotistsou.koinoxrista.service.split.SplitCalculator;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BillService {

    private final Map<SplitRule, SplitCalculator> calculators;
    private final BillRepository billRepository;
    private final CategoryRepository categoryRepository;
    private final DebtRepository debtRepository;

    public BillService(List<SplitCalculator> calculators,
                       BillRepository billRepository,
                       CategoryRepository categoryRepository,
                       DebtRepository debtRepository) {
        this.calculators = calculators.stream()
                .collect(Collectors.toMap(SplitCalculator::supportedRule, Function.identity()));
        this.billRepository = billRepository;
        this.categoryRepository = categoryRepository;
        this.debtRepository = debtRepository;
    }

    @Transactional
    public Bill registerBill(Bill bill) {
        Category category = categoryRepository.findById(bill.getCategory().getId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Category not found: " + bill.getCategory().getId()));

        if (bill instanceof GasBill && category.getSplitRule() != SplitRule.METER_BASED) {
            throw new IllegalArgumentException(
                    "A gas bill needs a meter-based category, got: " + category.getName());
        }

        bill.setCategory(category);
        bill.setSplitRule(category.getSplitRule());

        SplitCalculator calculator = calculators.get(bill.getSplitRule());
        if (calculator == null) {
            throw new IllegalStateException("No calculator for rule " + bill.getSplitRule());
        }

        Bill savedBill = billRepository.save(bill);
        Map<Apartment, BigDecimal> shares = calculator.calculate(savedBill, category.getApartments());

        List<Debt> debts = shares.entrySet().stream()
                .map(share -> toDebt(savedBill, share.getKey(), share.getValue()))
                .toList();
        debtRepository.saveAll(debts);

        return savedBill;
    }

    @Transactional(readOnly = true)
    public Map<Bill, List<Debt>> findBillsWithDebts() {
        return debtRepository.findAllWithBillAndApartment().stream()
                .collect(Collectors.groupingBy(Debt::getBill, LinkedHashMap::new, Collectors.toList()));
    }

    @Transactional
    public void deleteBill(Long billId) {
        Bill bill = billRepository.findById(billId)
                .orElseThrow(() -> new EntityNotFoundException("Bill not found: " + billId));

        // Debts first: debt.bill_id is a foreign key to bill
        debtRepository.deleteByBillId(billId);
        billRepository.delete(bill);
    }

    private Debt toDebt(Bill bill, Apartment apartment, BigDecimal amount) {
        Debt debt = new Debt();
        debt.setBill(bill);
        debt.setApartment(apartment);
        debt.setAmount(amount);
        return debt;
    }
}