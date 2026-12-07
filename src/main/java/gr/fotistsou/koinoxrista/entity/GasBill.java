package gr.fotistsou.koinoxrista.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "gas_bill")
public class GasBill extends Bill {
    @Column(name = "meter_apartment_reading", nullable = false)
    private Integer meterApartmentReading;   // M1: the meterApartment's own meter (right meter, 1st floor)

    @Column(name = "other_apartment_reading", nullable = false)
    private Integer otherApartmentReading;   // M0: the other participant's meter (left meter, ground floor)

    // Snapshot of the previous gas bill's readings, taken at registration. Null on the first gas bill.
    @Column(name = "previous_meter_apartment_reading")
    private Integer previousMeterApartmentReading;

    @Column(name = "previous_other_apartment_reading")
    private Integer previousOtherApartmentReading;

    @Column(name = "consumption_charge", precision = 10, scale = 2, nullable = false)
    private BigDecimal consumptionCharge;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "meter_apartment_id", nullable = false)
    private Apartment meterApartment;

    public Integer getOtherApartmentReading() {
        return otherApartmentReading;
    }

    public void setOtherApartmentReading(Integer otherApartmentReading) {
        this.otherApartmentReading = otherApartmentReading;
    }

    public Integer getMeterApartmentReading() {
        return meterApartmentReading;
    }

    public void setMeterApartmentReading(Integer meterApartmentReading) {
        this.meterApartmentReading = meterApartmentReading;
    }

    public Integer getPreviousMeterApartmentReading() {
        return previousMeterApartmentReading;
    }

    public void setPreviousMeterApartmentReading(Integer previousMeterApartmentReading) {
        this.previousMeterApartmentReading = previousMeterApartmentReading;
    }

    public Integer getPreviousOtherApartmentReading() {
        return previousOtherApartmentReading;
    }

    public void setPreviousOtherApartmentReading(Integer previousOtherApartmentReading) {
        this.previousOtherApartmentReading = previousOtherApartmentReading;
    }

    public BigDecimal getConsumptionCharge() {
        return consumptionCharge;
    }

    public void setConsumptionCharge(BigDecimal consumptionCharge) {
        this.consumptionCharge = consumptionCharge;
    }

    public Apartment getMeterApartment() {
        return meterApartment;
    }

    public void setMeterApartment(Apartment meterApartment) {
        this.meterApartment = meterApartment;
    }

    @Override
    public String toString() {
        return "GasBill{" +
                super.toString() +
                ", otherApartmentReading=" + otherApartmentReading +
                ", meterApartmentReading=" + meterApartmentReading +
                ", previousMeterApartmentReading=" + previousMeterApartmentReading +
                ", previousOtherApartmentReading=" + previousOtherApartmentReading +
                ", consumptionCharge=" + consumptionCharge +
                ", meterApartmentId=" + (meterApartment != null ? meterApartment.getId() : null) +
                '}';
    }
}
