package gr.fotistsou.koinoxrista.service.export;

import gr.fotistsou.koinoxrista.dto.ApartmentBalance;
import gr.fotistsou.koinoxrista.entity.Apartment;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.Category;
import gr.fotistsou.koinoxrista.entity.Debt;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static gr.fotistsou.koinoxrista.service.export.BillWorkbookWriter.BALANCES_SHEET;
import static gr.fotistsou.koinoxrista.service.export.BillWorkbookWriter.DEBTS_SHEET;
import static org.assertj.core.api.Assertions.assertThat;

class BillWorkbookWriterTest {

    private final BillWorkbookWriter writer = new BillWorkbookWriter();

    @Test
    void writesOneRowPerDebtWithDatesAndAmountsAsNumbers() throws IOException {
        Bill january = bill("Φυσικό αέριο", "44.91", LocalDate.of(2026, 1, 15));
        List<Debt> debts = List.of(
                debt(january, apartment(2L, "1ος"), "23.26"),
                debt(january, apartment(1L, "Ισόγειο"), "21.65"));

        try (Workbook workbook = writeAndReadBack(debts, List.of())) {
            Sheet sheet = workbook.getSheet(DEBTS_SHEET);
            assertThat(sheet.getLastRowNum()).isEqualTo(2); // header + 2 debts

            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Ημερομηνία");

            Row first = sheet.getRow(1);
            assertThat(first.getCell(0).getLocalDateTimeCellValue().toLocalDate())
                    .isEqualTo(LocalDate.of(2026, 1, 15));
            assertThat(first.getCell(1).getStringCellValue()).isEqualTo("Φυσικό αέριο");
            assertThat(first.getCell(2).getNumericCellValue()).isEqualTo(44.91);
            assertThat(first.getCell(3).getStringCellValue()).isEqualTo("1ος");
            assertThat(first.getCell(4).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(first.getCell(4).getNumericCellValue()).isEqualTo(23.26);

            assertThat(sheet.getRow(2).getCell(3).getStringCellValue()).isEqualTo("Ισόγειο");
        }
    }

    @Test
    void writesBalancesWithTheDifferenceOfDebtsAndPayments() throws IOException {
        ApartmentBalance balance = new ApartmentBalance(
                2L, "1ος", new BigDecimal("100.00"), new BigDecimal("60.50"));

        try (Workbook workbook = writeAndReadBack(List.of(), List.of(balance))) {
            Row row = workbook.getSheet(BALANCES_SHEET).getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("1ος");
            assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(100.00);
            assertThat(row.getCell(2).getNumericCellValue()).isEqualTo(60.50);
            assertThat(row.getCell(3).getNumericCellValue()).isEqualTo(39.50);
        }
    }

    @Test
    void emptyDataGivesBothSheetsWithOnlyTheirHeaders() throws IOException {
        try (Workbook workbook = writeAndReadBack(List.of(), List.of())) {
            assertThat(workbook.getSheetAt(0).getSheetName()).isEqualTo(DEBTS_SHEET);
            assertThat(workbook.getSheetAt(1).getSheetName()).isEqualTo(BALANCES_SHEET);
            assertThat(workbook.getSheet(DEBTS_SHEET).getLastRowNum()).isZero();
            assertThat(workbook.getSheet(BALANCES_SHEET).getLastRowNum()).isZero();
        }
    }

    // Writes to memory and parses the bytes back, the way Excel would open the file.
    private Workbook writeAndReadBack(List<Debt> debts, List<ApartmentBalance> balances) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(debts, balances, out);
        return new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
    }

    private Bill bill(String categoryName, String amount, LocalDate date) {
        Category category = new Category();
        category.setName(categoryName);
        Bill bill = new Bill();
        bill.setCategory(category);
        bill.setAmount(new BigDecimal(amount));
        bill.setBillDate(date);
        return bill;
    }

    private Debt debt(Bill bill, Apartment apartment, String amount) {
        Debt debt = new Debt();
        debt.setBill(bill);
        debt.setApartment(apartment);
        debt.setAmount(new BigDecimal(amount));
        return debt;
    }

    private Apartment apartment(Long id, String name) {
        Apartment apartment = new Apartment();
        apartment.setName(name);
        ReflectionTestUtils.setField(apartment, "id", id);
        return apartment;
    }
}