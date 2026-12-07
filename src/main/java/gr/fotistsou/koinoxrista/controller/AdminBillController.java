package gr.fotistsou.koinoxrista.controller;

import gr.fotistsou.koinoxrista.dto.BillForm;
import gr.fotistsou.koinoxrista.entity.Bill;
import gr.fotistsou.koinoxrista.entity.Category;
import gr.fotistsou.koinoxrista.entity.GasBill;
import gr.fotistsou.koinoxrista.enums.SplitRule;
import gr.fotistsou.koinoxrista.repository.CategoryRepository;
import gr.fotistsou.koinoxrista.service.BillService;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
@RequestMapping("/admin/bills")
public class AdminBillController {

    private final CategoryRepository categoryRepository;
    private final BillService billService;

    public AdminBillController(CategoryRepository categoryRepository, BillService billService) {
        this.categoryRepository = categoryRepository;
        this.billService = billService;
    }

    @ModelAttribute("categories")
    public List<Category> categories() {
        return categoryRepository.findBySplitRuleOrderByNameAsc(SplitRule.EQUAL_SPLIT);
    }

    @GetMapping("/new")
    public String showForm(Model model) {
        model.addAttribute("billForm", new BillForm());
        return "admin/bill-form";
    }

    @PostMapping
    public String registerBill(@Valid @ModelAttribute("billForm") BillForm billForm,
                               BindingResult bindingResult,
                               RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return "admin/bill-form";
        }

        Bill bill = new Bill();
        bill.setAmount(billForm.getAmount());
        bill.setBillDate(billForm.getBillDate());
        bill.setCategory(categoryRepository.getReferenceById(billForm.getCategoryId()));

        Bill saved;
        try {
            saved = billService.registerBill(bill);
        } catch (IllegalArgumentException e) {
            bindingResult.reject("billError", e.getMessage());
            return "admin/bill-form";
        }

        redirectAttributes.addFlashAttribute("successMessage",
                "Καταχωρίστηκε: " + saved.getCategory().getName() + ", " + saved.getAmount() + " €");
        return "redirect:/admin/bills/new";
    }

    @GetMapping
    public String listBills(Model model) {
        model.addAttribute("billsWithDebts", billService.findBillsWithDebts());
        return "admin/bills";
    }

    @GetMapping("/{id}/edit")
    public String showEditForm(@PathVariable Long id, Model model) {
        Bill bill;
        try {
            bill = billService.findBill(id);
        } catch (EntityNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        }
        if (bill instanceof GasBill) {
            return "redirect:/admin/gas-bills/" + id + "/edit";
        }

        BillForm billForm = new BillForm();
        billForm.setId(bill.getId());
        billForm.setAmount(bill.getAmount());
        billForm.setBillDate(bill.getBillDate());
        billForm.setCategoryId(bill.getCategory().getId());

        model.addAttribute("billForm", billForm);
        return "admin/bill-form";
    }

    @PostMapping("/{id}")
    public String updateBill(@PathVariable Long id,
                             @Valid @ModelAttribute("billForm") BillForm billForm,
                             BindingResult bindingResult,
                             RedirectAttributes redirectAttributes) {
        billForm.setId(id); // the path decides which bill is edited, not the submitted form

        if (bindingResult.hasErrors()) {
            return "admin/bill-form";
        }

        Bill updated;
        try {
            updated = billService.updateBill(id, billForm.getAmount(), billForm.getBillDate(), billForm.getCategoryId());
        } catch (EntityNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            bindingResult.reject("billError", e.getMessage());
            return "admin/bill-form";
        }

        redirectAttributes.addFlashAttribute("successMessage",
                "Ενημερώθηκε: " + updated.getCategory().getName() + ", " + updated.getAmount() + " €");
        return "redirect:/admin/bills";
    }

    @PostMapping("/{id}/delete")
    public String deleteBill(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            billService.deleteBill(id);
        } catch (EntityNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            redirectAttributes.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/admin/bills";
        }
        redirectAttributes.addFlashAttribute("successMessage",
                "Ο λογαριασμός και οι οφειλές του διαγράφηκαν.");
        return "redirect:/admin/bills";
    }
}