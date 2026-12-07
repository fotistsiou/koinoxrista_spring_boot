package gr.fotistsou.koinoxrista.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDate;

public class GasBillForm {
    // null = create, set = edit. Always taken from the URL path, never trusted from the request.
    private Long id;

    @NotNull(message = "Το ποσό είναι υποχρεωτικό")
    @Digits(integer = 8, fraction = 2, message = "Έως 8 ακέραια και 2 δεκαδικά ψηφία")
    private BigDecimal amount;

    @NotNull(message = "Η κατανάλωση (Ω) είναι υποχρεωτική")
    @Digits(integer = 8, fraction = 2, message = "Έως 8 ακέραια και 2 δεκαδικά ψηφία")
    private BigDecimal consumptionCharge;

    @NotNull(message = "Η ένδειξη Μ1 είναι υποχρεωτική")
    @PositiveOrZero(message = "Η ένδειξη δεν μπορεί να είναι αρνητική")
    private Integer meterApartmentReading;

    @NotNull(message = "Η ένδειξη Μ0 είναι υποχρεωτική")
    @PositiveOrZero(message = "Η ένδειξη δεν μπορεί να είναι αρνητική")
    private Integer otherApartmentReading;

    @NotNull(message = "Το διαμέρισμα του μετρητή είναι υποχρεωτικό")
    private Long meterApartmentId;

    @NotNull(message = "Η κατηγορία είναι υποχρεωτική")
    private Long categoryId;

    @NotNull(message = "Η ημερομηνία είναι υποχρεωτική")
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate billDate;

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public BigDecimal getConsumptionCharge() {
        return consumptionCharge;
    }

    public void setConsumptionCharge(BigDecimal consumptionCharge) {
        this.consumptionCharge = consumptionCharge;
    }

    public Integer getMeterApartmentReading() {
        return meterApartmentReading;
    }

    public void setMeterApartmentReading(Integer meterApartmentReading) {
        this.meterApartmentReading = meterApartmentReading;
    }

    public Integer getOtherApartmentReading() {
        return otherApartmentReading;
    }

    public void setOtherApartmentReading(Integer otherApartmentReading) {
        this.otherApartmentReading = otherApartmentReading;
    }

    public Long getMeterApartmentId() {
        return meterApartmentId;
    }

    public void setMeterApartmentId(Long meterApartmentId) {
        this.meterApartmentId = meterApartmentId;
    }

    public Long getCategoryId() {
        return categoryId;
    }

    public void setCategoryId(Long categoryId) {
        this.categoryId = categoryId;
    }

    public LocalDate getBillDate() {
        return billDate;
    }

    public void setBillDate(LocalDate billDate) {
        this.billDate = billDate;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public boolean isEditing() {
        return id != null;
    }
}