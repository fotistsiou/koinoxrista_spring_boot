package gr.fotistsou.koinoxrista.service.export;

import gr.fotistsou.koinoxrista.dto.ApartmentBalance;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.Debt;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Writes debts and apartment balances to an .xlsx workbook.
 * Pure: no repository, no transaction; it only formats the data it is given.
 */
@Component
public class BillWorkbookWriter {

    static final String DEBTS_SHEET = "Λογαριασμοί";
    static final String BALANCES_SHEET = "Υπόλοιπα";

    private static final String[] DEBT_HEADERS =
            {"Ημερομηνία", "Κατηγορία", "Ποσό λογαριασμού", "Διαμέρισμα", "Μερίδιο"};
    private static final String[] BALANCE_HEADERS =
            {"Διαμέρισμα", "Χρεώσεις", "Πληρωμές", "Υπόλοιπο"};

    private static final int COLUMN_WIDTH = 20 * 256; // in 1/256 of a character

    public void write(List<Debt> debts, List<ApartmentBalance> balances, OutputStream out) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            Styles styles = Styles.of(workbook);
            writeDebtsSheet(workbook.createSheet(DEBTS_SHEET), debts, styles);
            writeBalancesSheet(workbook.createSheet(BALANCES_SHEET), balances, styles);
            workbook.write(out); // does not close out: the caller owns the stream
        }
    }

    private void writeDebtsSheet(Sheet sheet, List<Debt> debts, Styles styles) {
        writeHeader(sheet, DEBT_HEADERS, styles.header());
        int rowIndex = 1;
        for (Debt debt : debts) {
            Bill bill = debt.getBill();
            Row row = sheet.createRow(rowIndex++);
            dateCell(row, 0, bill.getBillDate(), styles.date());
            row.createCell(1).setCellValue(bill.getCategory().getName());
            moneyCell(row, 2, bill.getAmount(), styles.money());
            row.createCell(3).setCellValue(debt.getApartment().getName());
            moneyCell(row, 4, debt.getAmount(), styles.money());
        }
        finish(sheet, DEBT_HEADERS.length);
    }

    private void writeBalancesSheet(Sheet sheet, List<ApartmentBalance> balances, Styles styles) {
        writeHeader(sheet, BALANCE_HEADERS, styles.header());
        int rowIndex = 1;
        for (ApartmentBalance balance : balances) {
            Row row = sheet.createRow(rowIndex++);
            row.createCell(0).setCellValue(balance.apartmentName());
            moneyCell(row, 1, balance.totalDebts(), styles.money());
            moneyCell(row, 2, balance.totalPayments(), styles.money());
            moneyCell(row, 3, balance.balance(), styles.money());
        }
        finish(sheet, BALANCE_HEADERS.length);
    }

    private void writeHeader(Sheet sheet, String[] headers, CellStyle style) {
        Row row = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(style);
        }
    }

    private void dateCell(Row row, int column, LocalDate value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    // Excel stores every number as a double; BigDecimal is converted only here, at the boundary.
    private void moneyCell(Row row, int column, BigDecimal value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value.doubleValue());
        cell.setCellStyle(style);
    }

    private void finish(Sheet sheet, int columns) {
        for (int i = 0; i < columns; i++) {
            sheet.setColumnWidth(i, COLUMN_WIDTH);
        }
        sheet.createFreezePane(0, 1); // header stays visible while scrolling
        sheet.setAutoFilter(new CellRangeAddress(0, sheet.getLastRowNum(), 0, columns - 1));
    }

    // Styles are created once per workbook, not per cell: a workbook has a limit on styles.
    private record Styles(CellStyle header, CellStyle date, CellStyle money) {
        static Styles of(Workbook workbook) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle header = workbook.createCellStyle();
            header.setFont(bold);

            DataFormat format = workbook.createDataFormat();
            CellStyle date = workbook.createCellStyle();
            date.setDataFormat(format.getFormat("dd/mm/yyyy"));
            CellStyle money = workbook.createCellStyle();
            money.setDataFormat(format.getFormat("#,##0.00"));

            return new Styles(header, date, money);
        }
    }
}