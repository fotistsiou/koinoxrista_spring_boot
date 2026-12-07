package gr.fotistsou.koinoxrista;

import gr.fotistsou.koinoxrista.dto.ApartmentBalance;
import gr.fotistsou.koinoxrista.entity.*;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.*;
import gr.fotistsou.koinoxrista.service.BillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

class BillManagementIT extends IntegrationTestBase {

    @Autowired
    private ApartmentRepository apartmentRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private BillRepository billRepository;
    @Autowired
    private DebtRepository debtRepository;
    @Autowired
    private BillService billService;
    @Autowired
    private GasBillRepository gasBillRepository;

    private Apartment ground;
    private Apartment first;
    private Bill electricity;
    private Bill cleaning;
    private Category common;

    @BeforeEach
    void setUp() {
        ground = apartment("Ισόγειο");
        first = apartment("1ος");
        common = category("Ρεύμα κοινοχρήστων", SplitRule.EQUAL_SPLIT);

        // Created through the real service, so debts are calculated exactly as in production
        electricity = billService.registerBill(bill(common, "100.00"));
        cleaning = billService.registerBill(bill(common, "50.00"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deletingBillRemovesItsDebtsAndKeepsOthers() {
        assertThat(mvc.post().uri("/admin/bills/{id}/delete", electricity.getId()).with(csrf()))
                .hasStatus(HttpStatus.FOUND)
                .redirectedUrl().isEqualTo("/admin/bills");

        assertThat(billRepository.existsById(electricity.getId())).isFalse();
        assertThat(debtRepository.findAllWithBillAndApartment())
                .extracting(debt -> debt.getBill().getId())
                .containsOnly(cleaning.getId());

        // No stored totals: the balance follows automatically (50.00 / 2)
        ApartmentBalance balance = apartmentRepository.findBalance(ground.getId()).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("25.00");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deletingGasBillRemovesBothInheritanceRowsAndItsDebts() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        GasBill gasBill = new GasBill();
        gasBill.setCategory(gas);
        gasBill.setBillDate(LocalDate.of(2026, 1, 31));
        gasBill.setAmount(new BigDecimal("51.61"));
        gasBill.setConsumptionCharge(new BigDecimal("48.69"));
        gasBill.setMeterApartmentReading(115588);
        gasBill.setOtherApartmentReading(291955);
        gasBill.setMeterApartment(first);
        Bill saved = billService.registerBill(gasBill);

        assertThat(mvc.post().uri("/admin/bills/{id}/delete", saved.getId()).with(csrf()))
                .hasStatus(HttpStatus.FOUND);

        assertThat(billRepository.existsById(saved.getId())).isFalse();
        assertThat(debtRepository.findAllWithBillAndApartment())
                .extracting(Debt::getBill)
                .extracting(Bill::getId)
                .doesNotContain(saved.getId());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deletingMissingBillReturns404() {
        assertThat(mvc.post().uri("/admin/bills/{id}/delete", 999_999L).with(csrf()))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser
        // ROLE_USER
    void nonAdminCannotDeleteBills() {
        assertThat(mvc.post().uri("/admin/bills/{id}/delete", electricity.getId()).with(csrf()))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(billRepository.existsById(electricity.getId())).isTrue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void editingBillRecalculatesItsDebtsAndKeepsOthers() {
        assertThat(mvc.post().uri("/admin/bills/{id}", electricity.getId()).with(csrf())
                .param("amount", "80.00")
                .param("billDate", "2026-02-28")
                .param("categoryId", common.getId().toString()))
                .hasStatus(HttpStatus.FOUND)
                .redirectedUrl().isEqualTo("/admin/bills");

        Bill updated = billRepository.findById(electricity.getId()).orElseThrow();
        assertThat(updated.getAmount()).isEqualByComparingTo("80.00");
        assertThat(updated.getBillDate()).isEqualTo(LocalDate.of(2026, 2, 28));

        // Old debts replaced, not added to: exactly two, 80.00 / 2 each
        assertThat(debtRepository.findAllWithBillAndApartment())
                .filteredOn(debt -> debt.getBill().getId().equals(electricity.getId()))
                .hasSize(2)
                .allSatisfy(debt -> assertThat(debt.getAmount()).isEqualByComparingTo("40.00"));

        // The other bill is untouched: 40.00 (electricity) + 25.00 (cleaning)
        ApartmentBalance balance = apartmentRepository.findBalance(ground.getId()).orElseThrow();
        assertThat(balance.balance()).isEqualByComparingTo("65.00");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void invalidEditShowsEditFormAgainAndChangesNothing() {
        assertThat(mvc.post().uri("/admin/bills/{id}", electricity.getId()).with(csrf())
                .param("billDate", "2026-02-28")
                .param("categoryId", common.getId().toString())) // amount missing
                .hasStatusOk()
                .hasViewName("admin/bill-form")
                .bodyText().contains("Επεξεργασία λογαριασμού");

        Bill unchanged = billRepository.findById(electricity.getId()).orElseThrow();
        assertThat(unchanged.getAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void editingMissingBillReturns404() {
        assertThat(mvc.get().uri("/admin/bills/{id}/edit", 999_999L))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser
        // ROLE_USER
    void nonAdminCannotEditBills() {
        assertThat(mvc.post().uri("/admin/bills/{id}", electricity.getId()).with(csrf())
                .param("amount", "1.00")
                .param("billDate", "2026-02-28")
                .param("categoryId", common.getId().toString()))
                .hasStatus(HttpStatus.FORBIDDEN);

        Bill unchanged = billRepository.findById(electricity.getId()).orElseThrow();
        assertThat(unchanged.getAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    void secondGasBillIsSplitByMeterDifferencesSinceThePreviousOne() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        billService.registerBill(gasBill(gas, LocalDate.of(2025, 12, 31), "10.00", "5.00", 121233, 299161));
        Bill january = billService.registerBill(
                gasBill(gas, LocalDate.of(2026, 1, 31), "44.91", "42.53", 124057, 301780));

        GasBill saved = gasBillRepository.findById(january.getId()).orElseThrow();
        assertThat(saved.getPreviousMeterApartmentReading()).isEqualTo(121233);
        assertThat(saved.getPreviousOtherApartmentReading()).isEqualTo(299161);

        // January 2026 from the gas Excel: X1 = 23.26 (first floor), X0 = 21.65 (ground floor)
        Map<Long, BigDecimal> shares = debtRepository.findAllWithBillAndApartment().stream()
                .filter(debt -> debt.getBill().getId().equals(january.getId()))
                .collect(Collectors.toMap(debt -> debt.getApartment().getId(), Debt::getAmount));
        assertThat(shares.get(first.getId())).isEqualByComparingTo("23.26");
        assertThat(shares.get(ground.getId())).isEqualByComparingTo("21.65");
    }

    @Test
    void gasBillDatedBeforeTheLatestOneIsRejectedAndNothingIsSaved() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        billService.registerBill(gasBill(gas, LocalDate.of(2026, 1, 31), "44.91", "42.53", 124057, 301780));

        assertThatThrownBy(() -> billService.registerBill(
                gasBill(gas, LocalDate.of(2025, 12, 31), "10.00", "5.00", 121233, 299161)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dated after");

        assertThat(gasBillRepository.count()).isEqualTo(1);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void editingLatestGasBillRecalculatesFromThePreviousReadings() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        billService.registerBill(gasBill(gas, LocalDate.of(2025, 12, 31), "10.00", "5.00", 121233, 299161));
        // January entered with a typo in M1 (124000 instead of 124057)
        Bill january = billService.registerBill(
                gasBill(gas, LocalDate.of(2026, 1, 31), "44.91", "42.53", 124000, 301780));

        assertThat(mvc.post().uri("/admin/gas-bills/{id}", january.getId()).with(csrf())
                .param("categoryId", gas.getId().toString())
                .param("amount", "44.91")
                .param("consumptionCharge", "42.53")
                .param("meterApartmentReading", "124057")
                .param("otherApartmentReading", "301780")
                .param("meterApartmentId", first.getId().toString())
                .param("billDate", "2026-01-31"))
                .hasStatus(HttpStatus.FOUND)
                .redirectedUrl().isEqualTo("/admin/bills");

        // toMap would fail on a duplicate apartment, so this also proves the old debts are gone
        Map<Long, BigDecimal> shares = sharesOf(january);
        assertThat(shares.get(first.getId())).isEqualByComparingTo("23.26");
        assertThat(shares.get(ground.getId())).isEqualByComparingTo("21.65");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void olderGasBillCannotBeEditedOrDeleted() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        Bill december = billService.registerBill(
                gasBill(gas, LocalDate.of(2025, 12, 31), "10.00", "5.00", 121233, 299161));
        billService.registerBill(gasBill(gas, LocalDate.of(2026, 1, 31), "44.91", "42.53", 124057, 301780));

        assertThat(mvc.get().uri("/admin/gas-bills/{id}/edit", december.getId()))
                .hasStatus(HttpStatus.FOUND)
                .redirectedUrl().isEqualTo("/admin/bills");

        assertThat(mvc.post().uri("/admin/bills/{id}/delete", december.getId()).with(csrf()))
                .hasStatus(HttpStatus.FOUND)
                .flash().containsKey("errorMessage");

        assertThat(billRepository.existsById(december.getId())).isTrue();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void editLinkOfGasBillRedirectsToTheGasBillForm() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        Bill january = billService.registerBill(
                gasBill(gas, LocalDate.of(2026, 1, 31), "44.91", "42.53", 124057, 301780));

        assertThat(mvc.get().uri("/admin/bills/{id}/edit", january.getId()))
                .hasStatus(HttpStatus.FOUND)
                .redirectedUrl().isEqualTo("/admin/gas-bills/" + january.getId() + "/edit");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void editingGasBillToADateBeforeThePreviousOneIsRejected() {
        Category gas = category("Αέριο", SplitRule.METER_BASED);
        billService.registerBill(gasBill(gas, LocalDate.of(2025, 12, 31), "10.00", "5.00", 121233, 299161));
        Bill january = billService.registerBill(
                gasBill(gas, LocalDate.of(2026, 1, 31), "44.91", "42.53", 124057, 301780));

        assertThat(mvc.post().uri("/admin/gas-bills/{id}", january.getId()).with(csrf())
                .param("categoryId", gas.getId().toString())
                .param("amount", "44.91")
                .param("consumptionCharge", "42.53")
                .param("meterApartmentReading", "124057")
                .param("otherApartmentReading", "301780")
                .param("meterApartmentId", first.getId().toString())
                .param("billDate", "2025-12-15"))
                .hasStatusOk()
                .hasViewName("admin/gas-bill-form")
                .bodyText().contains("dated after");

        // Rolled back: the UPDATE may have been flushed before the check, but nothing was committed
        GasBill unchanged = gasBillRepository.findById(january.getId()).orElseThrow();
        assertThat(unchanged.getBillDate()).isEqualTo(LocalDate.of(2026, 1, 31));
    }

    // --- test data helpers ---

    private Apartment apartment(String name) {
        Apartment apartment = new Apartment();
        apartment.setName(name);
        return apartmentRepository.save(apartment);
    }

    private Category category(String name, SplitRule rule) {
        Category category = new Category();
        category.setName(name);
        category.setSplitRule(rule);
        category.setApartments(Set.of(ground, first));
        return categoryRepository.save(category);
    }

    private Bill bill(Category category, String amount) {
        Bill bill = new Bill();
        bill.setCategory(category);
        bill.setBillDate(LocalDate.of(2026, 1, 31));
        bill.setAmount(new BigDecimal(amount));
        return bill;
    }

    private GasBill gasBill(Category category, LocalDate billDate, String amount, String consumptionCharge,
                            int meterReading, int otherReading) {
        GasBill bill = new GasBill();
        bill.setCategory(category);
        bill.setBillDate(billDate);
        bill.setAmount(new BigDecimal(amount));
        bill.setConsumptionCharge(new BigDecimal(consumptionCharge));
        bill.setMeterApartmentReading(meterReading);
        bill.setOtherApartmentReading(otherReading);
        bill.setMeterApartment(first);
        return bill;
    }

    private Map<Long, BigDecimal> sharesOf(Bill bill) {
        return debtRepository.findAllWithBillAndApartment().stream()
                .filter(debt -> debt.getBill().getId().equals(bill.getId()))
                .collect(Collectors.toMap(debt -> debt.getApartment().getId(), Debt::getAmount));
    }
}