package gr.fotistsou.koinoxrista.service;

import gr.fotistsou.koinoxrista.entity.*;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.BillRepository;
import gr.fotistsou.koinoxrista.repository.CategoryRepository;
import gr.fotistsou.koinoxrista.repository.DebtRepository;
import gr.fotistsou.koinoxrista.repository.GasBillRepository;
import gr.fotistsou.koinoxrista.service.split.SplitCalculator;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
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
    private final GasBillRepository gasBillRepository;

    public BillService(List<SplitCalculator> calculators,
                       BillRepository billRepository,
                       CategoryRepository categoryRepository,
                       DebtRepository debtRepository,
                       GasBillRepository gasBillRepository) {
        this.calculators = calculators.stream()
                .collect(Collectors.toMap(SplitCalculator::supportedRule, Function.identity()));
        this.billRepository = billRepository;
        this.categoryRepository = categoryRepository;
        this.debtRepository = debtRepository;
        this.gasBillRepository = gasBillRepository;
    }

    @Transactional
    public Bill registerBill(Bill bill) {
        Category category = loadCategory(bill.getCategory().getId());
        checkBillMatchesCategory(bill, category);

        if (bill instanceof GasBill gasBill) {
            applyPreviousReadings(gasBill,
                    gasBillRepository.findFirstByCategoryIdOrderByBillDateDescIdDesc(category.getId()).orElse(null));
        }

        bill.setCategory(category);
        bill.setSplitRule(category.getSplitRule());

        Bill savedBill = billRepository.save(bill);
        recalculateDebts(savedBill, category);
        return savedBill;
    }

    @Transactional(readOnly = true)
    public Bill findBill(Long billId) {
        return billRepository.findById(billId)
                .orElseThrow(() -> new EntityNotFoundException("Bill not found: " + billId));
    }

    @Transactional
    public Bill updateBill(Long billId, BigDecimal amount, LocalDate billDate, Long categoryId) {
        Bill bill = billRepository.findById(billId)
                .orElseThrow(() -> new EntityNotFoundException("Bill not found: " + billId));

        if (bill instanceof GasBill) {
            throw new IllegalArgumentException("Gas bills are edited through the gas bill form");
        }

        Category category = loadCategory(categoryId);
        checkBillMatchesCategory(bill, category);

        bill.setAmount(amount);
        bill.setBillDate(billDate);
        bill.setCategory(category);
        bill.setSplitRule(category.getSplitRule());

        // Debts are derived data: drop the old ones, recalculate through the same path as registerBill
        debtRepository.deleteByBillId(billId);
        recalculateDebts(bill, category);

        return bill; // no save(): the bill is managed, dirty checking writes the UPDATE on commit
    }

    @Transactional(readOnly = true)
    public GasBill findLatestGasBill(Long billId) {
        return loadLatestGasBill(billId);
    }

    @Transactional
    public Bill updateGasBill(Long billId, GasBill changes) {
        GasBill gasBill = loadLatestGasBill(billId);
        Category category = loadCategory(changes.getCategory().getId());
        checkBillMatchesCategory(gasBill, category);

        gasBill.setAmount(changes.getAmount());
        gasBill.setConsumptionCharge(changes.getConsumptionCharge());
        gasBill.setMeterApartmentReading(changes.getMeterApartmentReading());
        gasBill.setOtherApartmentReading(changes.getOtherApartmentReading());
        gasBill.setMeterApartment(changes.getMeterApartment());
        gasBill.setBillDate(changes.getBillDate());
        gasBill.setCategory(category);
        gasBill.setSplitRule(category.getSplitRule());

        // Same rules as registration, checked against the bill before this one
        applyPreviousReadings(gasBill, gasBillRepository
                .findFirstByCategoryIdAndIdNotOrderByBillDateDescIdDesc(category.getId(), billId)
                .orElse(null));

        debtRepository.deleteByBillId(billId);
        recalculateDebts(gasBill, category);
        return gasBill;
    }

    @Transactional
    public void deleteBill(Long billId) {
        Bill bill = billRepository.findById(billId)
                .orElseThrow(() -> new EntityNotFoundException("Bill not found: " + billId));

        if (bill instanceof GasBill gasBill) {
            requireLatest(gasBill);
        }

        // Debts first: debt.bill_id is a foreign key to bill
        debtRepository.deleteByBillId(billId);
        billRepository.delete(bill);
    }

    @Transactional(readOnly = true)
    public Map<Bill, List<Debt>> findBillsWithDebts() {
        return debtRepository.findAllWithBillAndApartment().stream()
                .collect(Collectors.groupingBy(Debt::getBill, LinkedHashMap::new, Collectors.toList()));
    }

    private Category loadCategory(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new IllegalArgumentException("Category not found: " + categoryId));
    }

    // A gas bill needs a meter-based category, and a plain bill needs an equal-split one
    private void checkBillMatchesCategory(Bill bill, Category category) {
        boolean isGasBill = bill instanceof GasBill;
        boolean isMeterBased = category.getSplitRule() == SplitRule.METER_BASED;

        if (isGasBill && !isMeterBased) {
            throw new IllegalArgumentException(
                    "A gas bill needs a meter-based category, got: " + category.getName());
        }
        if (!isGasBill && isMeterBased) {
            throw new IllegalArgumentException(
                    "A plain bill needs an equal-split category, got: " + category.getName());
        }
    }

    private void recalculateDebts(Bill bill, Category category) {
        SplitCalculator calculator = calculators.get(bill.getSplitRule());
        if (calculator == null) {
            throw new IllegalStateException("No calculator for rule " + bill.getSplitRule());
        }

        Map<Apartment, BigDecimal> shares = calculator.calculate(bill, category.getApartments());
        List<Debt> debts = shares.entrySet().stream()
                .map(share -> toDebt(bill, share.getKey(), share.getValue()))
                .toList();
        debtRepository.saveAll(debts);
    }

    private Debt toDebt(Bill bill, Apartment apartment, BigDecimal amount) {
        Debt debt = new Debt();
        debt.setBill(bill);
        debt.setApartment(apartment);
        debt.setAmount(amount);
        return debt;
    }

    // Same rules on create and edit: copies the previous gas bill's readings so the calculator can use differences
    private void applyPreviousReadings(GasBill gasBill, GasBill previous) {
        if (previous == null) {
            // First gas bill of the category: its readings count as-is
            gasBill.setPreviousMeterApartmentReading(null);
            gasBill.setPreviousOtherApartmentReading(null);
            return;
        }
        if (!gasBill.getBillDate().isAfter(previous.getBillDate())) {
            throw new IllegalArgumentException(
                    "A gas bill must be dated after the previous one (" + previous.getBillDate() + ")");
        }
        if (!gasBill.getMeterApartment().getId().equals(previous.getMeterApartment().getId())) {
            throw new IllegalArgumentException(
                    "The meter apartment must be the same as in the previous gas bill");
        }
        if (gasBill.getMeterApartmentReading() < previous.getMeterApartmentReading()
                || gasBill.getOtherApartmentReading() < previous.getOtherApartmentReading()) {
            throw new IllegalArgumentException(
                    "A meter reading is lower than in the previous gas bill");
        }
        gasBill.setPreviousMeterApartmentReading(previous.getMeterApartmentReading());
        gasBill.setPreviousOtherApartmentReading(previous.getOtherApartmentReading());
    }

    private GasBill loadLatestGasBill(Long billId) {
        Bill bill = billRepository.findById(billId)
                .orElseThrow(() -> new EntityNotFoundException("Bill not found: " + billId));
        if (!(bill instanceof GasBill gasBill)) {
            throw new EntityNotFoundException("Gas bill not found: " + billId);
        }
        requireLatest(gasBill);
        return gasBill;
    }

    // Later gas bills hold a snapshot of this bill's readings, so only the latest one may change
    private void requireLatest(GasBill gasBill) {
        boolean isLatest = gasBillRepository
                .findFirstByCategoryIdOrderByBillDateDescIdDesc(gasBill.getCategory().getId())
                .map(latest -> latest.getId().equals(gasBill.getId()))
                .orElse(false);
        if (!isLatest) {
            throw new IllegalArgumentException("Only the latest gas bill can be changed or deleted");
        }
    }
}