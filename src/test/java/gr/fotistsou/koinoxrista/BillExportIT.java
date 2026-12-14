package gr.fotistsou.koinoxrista;

import gr.fotistsou.koinoxrista.entity.Apartment;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.Category;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.ApartmentRepository;
import gr.fotistsou.koinoxrista.repository.CategoryRepository;
import gr.fotistsou.koinoxrista.service.BillService;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class BillExportIT extends IntegrationTestBase {

    @Autowired
    private ApartmentRepository apartmentRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private BillService billService;

    private Apartment ground;
    private Apartment first;

    @BeforeEach
    void setUp() {
        ground = apartment("Ισόγειο");
        first = apartment("1ος");
        Category common = category("Ρεύμα κοινοχρήστων");

        // Through the real service, so the debts are 50.00 / 50.00 as in production
        Bill electricity = new Bill();
        electricity.setCategory(common);
        electricity.setBillDate(LocalDate.of(2026, 1, 31));
        electricity.setAmount(new BigDecimal("100.00"));
        billService.registerBill(electricity);
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminDownloadsWorkbookWithDebtsAndBalances() throws IOException {
        MvcTestResult result = mvc.get().uri("/admin/bills/export").exchange();

        assertThat(result)
                .hasStatusOk()
                .hasContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .startsWith("attachment")
                .contains("koinoxrista-")
                .contains(".xlsx");

        byte[] body = result.getResponse().getContentAsByteArray();
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            Sheet debts = workbook.getSheet("Λογαριασμοί");
            assertThat(debts.getLastRowNum()).isEqualTo(2); // header + one debt per apartment

            Sheet balances = workbook.getSheet("Υπόλοιπα");
            assertThat(balances.getRow(1).getCell(0).getStringCellValue()).isEqualTo("Ισόγειο");
            assertThat(balances.getRow(1).getCell(3).getNumericCellValue()).isEqualTo(50.00);
        }
    }

    @Test
    @WithMockUser // ROLE_USER
    void residentCannotExport() {
        assertThat(mvc.get().uri("/admin/bills/export"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void anonymousIsSentToLogin() {
        assertThat(mvc.get().uri("/admin/bills/export"))
                .hasStatus(HttpStatus.FOUND)
                .redirectedUrl().contains("/login");
    }

    private Apartment apartment(String name) {
        Apartment apartment = new Apartment();
        apartment.setName(name);
        return apartmentRepository.save(apartment);
    }

    private Category category(String name) {
        Category category = new Category();
        category.setName(name);
        category.setSplitRule(SplitRule.EQUAL_SPLIT);
        category.setApartments(Set.of(ground, first));
        return categoryRepository.save(category);
    }
}