package gr.fotistsou.koinoxrista.controller;

import gr.fotistsou.koinoxrista.dto.GasBillForm;
import gr.fotistsou.koinoxrista.entity.Apartment;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.Category;
import gr.fotistsou.koinoxrista.entity.GasBill;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.ApartmentRepository;
import gr.fotistsou.koinoxrista.repository.CategoryRepository;
import gr.fotistsou.koinoxrista.service.BillService;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Controller
@RequestMapping("/admin/gas-bills")
public class AdminGasBillController {

    private final CategoryRepository categoryRepository;
    private final ApartmentRepository apartmentRepository;
    private final BillService billService;

    public AdminGasBillController(CategoryRepository categoryRepository,
                                  ApartmentRepository apartmentRepository,
                                  BillService billService) {
        this.categoryRepository = categoryRepository;
        this.apartmentRepository = apartmentRepository;
        this.billService = billService;
    }

    @ModelAttribute("categories")
    public List<Category> categories() {
        return categoryRepository.findBySplitRuleOrderByNameAsc(SplitRule.METER_BASED);
    }

    @ModelAttribute("apartments")
    public List<Apartment> apartments() {
        return apartmentRepository.findAll();
    }

    @GetMapping("/new")
    public String showForm(Model model) {
        model.addAttribute("gasBillForm", new GasBillForm());
        return "admin/gas-bill-form";
    }

    @PostMapping
    public String registerGasBill(@Valid @ModelAttribute("gasBillForm") GasBillForm form,
                                  BindingResult bindingResult,
                                  RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "admin/gas-bill-form";
        }

        GasBill bill = toGasBill(form);

        Bill saved;
        try {
            saved = billService.registerBill(bill);
        } catch (IllegalArgumentException e) {
            bindingResult.reject("billError", e.getMessage());
            return "admin/gas-bill-form";
        }

        redirectAttributes.addFlashAttribute("successMessage",
                "Καταχωρίστηκε λογαριασμός αερίου: " + saved.getAmount() + " €");
        return "redirect:/admin/gas-bills/new";
    }

    @GetMapping("/{id}/edit")
    public String showEditForm(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        GasBill bill;
        try {
            bill = billService.findLatestGasBill(id);
        } catch (EntityNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/bills";
        }

        GasBillForm form = new GasBillForm();
        form.setId(bill.getId());
        form.setAmount(bill.getAmount());
        form.setConsumptionCharge(bill.getConsumptionCharge());
        form.setMeterApartmentReading(bill.getMeterApartmentReading());
        form.setOtherApartmentReading(bill.getOtherApartmentReading());
        form.setMeterApartmentId(bill.getMeterApartment().getId());
        form.setCategoryId(bill.getCategory().getId());
        form.setBillDate(bill.getBillDate());

        model.addAttribute("gasBillForm", form);
        return "admin/gas-bill-form";
    }

    @PostMapping("/{id}")
    public String updateGasBill(@PathVariable Long id,
                                @Valid @ModelAttribute("gasBillForm") GasBillForm form,
                                BindingResult bindingResult,
                                RedirectAttributes redirectAttributes) {
        form.setId(id); // the path decides which bill is edited, not the submitted form

        if (bindingResult.hasErrors()) {
            return "admin/gas-bill-form";
        }

        Bill updated;
        try {
            updated = billService.updateGasBill(id, toGasBill(form));
        } catch (EntityNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            bindingResult.reject("billError", e.getMessage());
            return "admin/gas-bill-form";
        }

        redirectAttributes.addFlashAttribute("successMessage",
                "Ενημερώθηκε λογαριασμός αερίου: " + updated.getAmount() + " €");
        return "redirect:/admin/bills";
    }

    // One mapping for create and edit; references are enough, BillService loads what it needs
    private GasBill toGasBill(GasBillForm form) {
        GasBill bill = new GasBill();
        bill.setAmount(form.getAmount());
        bill.setConsumptionCharge(form.getConsumptionCharge());
        bill.setMeterApartmentReading(form.getMeterApartmentReading());
        bill.setOtherApartmentReading(form.getOtherApartmentReading());
        bill.setMeterApartment(apartmentRepository.getReferenceById(form.getMeterApartmentId()));
        bill.setBillDate(form.getBillDate());
        bill.setCategory(categoryRepository.getReferenceById(form.getCategoryId()));
        return bill;
    }
}