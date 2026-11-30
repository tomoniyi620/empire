package com.empire.investments.dto;

import com.empire.investments.model.Invoice;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class InvoiceDto {

    @NotBlank
    @Size(max = 200)
    private String clientName;

    @Email
    @Size(max = 200)
    private String clientEmail;

    private String clientAddress;

    @NotNull
    private LocalDate issueDate;

    private LocalDate dueDate;

    private Invoice.Status status;

    @Pattern(regexp = "^[A-Z]{3}$")
    private String currency;

    @DecimalMin("0") @DecimalMax("100")
    private BigDecimal taxRate;

    private String notes;

    @NotEmpty
    @Valid
    private List<LineItem> items = new ArrayList<>();

    @Data
    public static class LineItem {
        @NotBlank
        @Size(max = 500)
        private String description;

        @NotNull @DecimalMin("0")
        private BigDecimal quantity;

        @NotNull @DecimalMin("0")
        private BigDecimal unitPrice;
    }
}
