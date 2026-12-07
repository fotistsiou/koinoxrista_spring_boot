package gr.fotistsou.koinoxrista.service.split;

import gr.fotistsou.koinoxrista.entity.Apartment;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.GasBill;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MeterBasedSplitCalculatorTest {

    private MeterBasedSplitCalculator calculator;
    private Apartment groundFloor;
    private Apartment firstFloor;
    private Apartment secondFloor;

    @BeforeEach
    void setUp() {
        calculator = new MeterBasedSplitCalculator();
        groundFloor = apartment(1L, "Ισόγειο");
        firstFloor = apartment(2L, "1ος");
        secondFloor = apartment(3L, "2ος");
    }

    // Real months from the 2026 gas Excel (rows "Χ1 σωστό" / "Χ0 σωστό"), rounded to cents.
    // M1 = first floor (meter apartment), M0 = ground floor. Empty previous readings = first gas bill.
    @ParameterizedTest(name = "{index}: amount={0}, Ω={1}, M1 {2}->{4}, M0 {3}->{5} -> X1={6}, X0={7}")
    @CsvSource({
            "44.91,  42.53,  121233, 299161, 124057, 301780, 23.26, 21.65",   // January: previous = December 2025
            "161.25, 126.74, 124057, 301780, 126462, 307313, 55.65, 105.60",  // February
            "13.81,  13.03,  127811, 312427, 127811, 312487, 0.39,  13.42",   // May: first floor did not run
            "1.28,   6.69,   127811, 312487, 127811, 312487, 0.64,  0.64",    // June: neither ran -> Ω 50/50
            "16.29,  15.37,  127873, 312487, 128596, 312487, 15.83, 0.46",    // November: ground floor did not run
            "50.00,  40.00,  ,       ,       100,    300,    15.00, 35.00"    // first gas bill: readings as-is
    })
    void matchesExcelResults(BigDecimal amount, BigDecimal consumptionCharge,
                             Integer previousMeterReading, Integer previousOtherReading,
                             Integer meterReading, Integer otherReading,
                             BigDecimal expectedMeterShare, BigDecimal expectedOtherShare) {
        GasBill bill = gasBill(amount, consumptionCharge,
                previousMeterReading, previousOtherReading, meterReading, otherReading, firstFloor);

        Map<Apartment, BigDecimal> result = calculator.calculate(bill, Set.of(groundFloor, firstFloor));

        assertThat(result.get(firstFloor)).isEqualByComparingTo(expectedMeterShare);
        assertThat(result.get(groundFloor)).isEqualByComparingTo(expectedOtherShare);
        assertThat(sum(result)).isEqualByComparingTo(amount);
    }

    @Test
    void throwsWhenAReadingIsLowerThanThePreviousOne() {
        GasBill bill = gasBill(new BigDecimal("44.91"), new BigDecimal("42.53"),
                121233, 299161, 121000, 301780, firstFloor);

        assertThatThrownBy(() -> calculator.calculate(bill, Set.of(groundFloor, firstFloor)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lower than the previous one");
    }

    @Test
    void throwsWhenBillIsNotAGasBill() {
        Bill plainBill = new Bill();
        plainBill.setAmount(new BigDecimal("10.00"));

        assertThatThrownBy(() -> calculator.calculate(plainBill, Set.of(groundFloor, firstFloor)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requires a GasBill");
    }

    @Test
    void throwsWhenParticipantsAreNotExactlyTwo() {
        GasBill bill = gasBill(new BigDecimal("44.91"), new BigDecimal("42.53"),
                121233, 299161, 124057, 301780, firstFloor);

        assertThatThrownBy(() -> calculator.calculate(bill, Set.of(groundFloor, firstFloor, secondFloor)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exactly 2 participants");
    }

    @Test
    void throwsWhenMeterApartmentIsNotAParticipant() {
        GasBill bill = gasBill(new BigDecimal("44.91"), new BigDecimal("42.53"),
                121233, 299161, 124057, 301780, secondFloor);

        assertThatThrownBy(() -> calculator.calculate(bill, Set.of(groundFloor, firstFloor)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a participant");
    }

    // --- test helpers ---

    private Apartment apartment(Long id, String name) {
        Apartment apartment = new Apartment();
        apartment.setName(name);
        ReflectionTestUtils.setField(apartment, "id", id);
        return apartment;
    }

    private GasBill gasBill(BigDecimal amount, BigDecimal consumptionCharge,
                            Integer previousMeterReading, Integer previousOtherReading,
                            Integer meterReading, Integer otherReading, Apartment meterApartment) {
        GasBill bill = new GasBill();
        bill.setAmount(amount);
        bill.setConsumptionCharge(consumptionCharge);
        bill.setPreviousMeterApartmentReading(previousMeterReading);
        bill.setPreviousOtherApartmentReading(previousOtherReading);
        bill.setMeterApartmentReading(meterReading);
        bill.setOtherApartmentReading(otherReading);
        bill.setMeterApartment(meterApartment);
        return bill;
    }

    private BigDecimal sum(Map<Apartment, BigDecimal> result) {
        return result.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
