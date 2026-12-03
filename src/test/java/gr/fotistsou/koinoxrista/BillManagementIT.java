package gr.fotistsou.koinoxrista;

import gr.fotistsou.koinoxrista.dto.ApartmentBalance;
import gr.fotistsou.koinoxrista.entity.Apartment;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.Category;
import gr.fotistsou.koinoxrista.entity.Debt;
import gr.fotistsou.koinoxrista.entity.GasBill;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.ApartmentRepository;
import gr.fotistsou.koinoxrista.repository.BillRepository;
import gr.fotistsou.koinoxrista.repository.CategoryRepository;
import gr.fotistsou.koinoxrista.repository.DebtRepository;
import gr.fotistsou.koinoxrista.service.BillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

class BillManagementIT extends IntegrationTestBase {

    @Autowired private ApartmentRepository apartmentRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private BillRepository billRepository;
    @Autowired private DebtRepository debtRepository;
    @Autowired private BillService billService;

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
        gasBill.setMeterFloor(115588);
        gasBill.setMeterTotal(291955);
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
    @WithMockUser // ROLE_USER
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
    @WithMockUser // ROLE_USER
    void nonAdminCannotEditBills() {
        assertThat(mvc.post().uri("/admin/bills/{id}", electricity.getId()).with(csrf())
                .param("amount", "1.00")
                .param("billDate", "2026-02-28")
                .param("categoryId", common.getId().toString()))
                .hasStatus(HttpStatus.FORBIDDEN);

        Bill unchanged = billRepository.findById(electricity.getId()).orElseThrow();
        assertThat(unchanged.getAmount()).isEqualByComparingTo("100.00");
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
}