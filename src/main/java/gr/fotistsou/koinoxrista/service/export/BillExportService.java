package gr.fotistsou.koinoxrista.service.export;

import gr.fotistsou.koinoxrista.repository.ApartmentRepository;
import gr.fotistsou.koinoxrista.repository.DebtRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

@Service
public class BillExportService {

    private final DebtRepository debtRepository;
    private final ApartmentRepository apartmentRepository;
    private final BillWorkbookWriter writer;

    public BillExportService(DebtRepository debtRepository,
                             ApartmentRepository apartmentRepository,
                             BillWorkbookWriter writer) {
        this.debtRepository = debtRepository;
        this.apartmentRepository = apartmentRepository;
        this.writer = writer;
    }

    @Transactional(readOnly = true)
    public byte[] exportWorkbook() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            writer.write(debtRepository.findAllWithBillAndApartment(),
                    apartmentRepository.findAllBalances(),
                    out);
        } catch (IOException e) {
            // Writing to memory does not really fail; this keeps the checked exception out of the controller
            throw new UncheckedIOException("Could not build the Excel export", e);
        }
        return out.toByteArray();
    }
}