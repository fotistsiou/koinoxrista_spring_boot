package gr.fotistsou.koinoxrista.controller;

import gr.fotistsou.koinoxrista.service.export.BillExportService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.LocalDate;

@Controller
public class AdminBillExportController {

    static final MediaType XLSX = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final BillExportService billExportService;

    public AdminBillExportController(BillExportService billExportService) {
        this.billExportService = billExportService;
    }

    @GetMapping("/admin/bills/export")
    public ResponseEntity<byte[]> exportBills() {
        String filename = "koinoxrista-" + LocalDate.now() + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .body(billExportService.exportWorkbook());
    }
}