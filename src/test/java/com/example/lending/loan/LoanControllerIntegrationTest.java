package com.example.lending.loan;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.lending.borrower.Borrower;
import com.example.lending.borrower.BorrowerRepository;
import com.example.lending.borrower.BorrowerStatus;
import com.example.lending.loanapplication.LoanApplicationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LoanControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private BorrowerRepository borrowerRepository;

    @Autowired
    private LoanApplicationRepository loanApplicationRepository;

    @Autowired
    private LoanRepository loanRepository;

    @Autowired
    private InstallmentRepository installmentRepository;

    @BeforeEach
    void clean() {
        installmentRepository.deleteAll();
        loanRepository.deleteAll();
        loanApplicationRepository.deleteAll();
        borrowerRepository.deleteAll();
    }

    @Test
    void getLoanReturnsTotalsAndOrderedSchedule() throws Exception {
        String loanId = approveExampleLoan("25000.00", 24, "12.50", LocalDate.now().plusDays(10));

        MvcResult result = mockMvc.perform(get("/api/loans/{id}", loanId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.loanId").value(loanId))
                .andExpect(jsonPath("$.principal").value(25000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(12.50))
                .andExpect(jsonPath("$.termMonths").value(24))
                .andExpect(jsonPath("$.monthlyInstalment").value(1182.68))
                .andExpect(jsonPath("$.totalPayable").value(28384.37))
                .andExpect(jsonPath("$.totalInterest").value(3384.37))
                .andExpect(jsonPath("$.status").value("PENDING_DISBURSEMENT"))
                .andExpect(jsonPath("$.schedule", hasSize(24)))
                .andExpect(jsonPath("$.schedule[0].sequence").value(1))
                .andExpect(jsonPath("$.schedule[0].openingBalance").value(25000.00))
                .andExpect(jsonPath("$.schedule[0].principal").value(922.26))
                .andExpect(jsonPath("$.schedule[0].interest").value(260.42))
                .andExpect(jsonPath("$.schedule[0].total").value(1182.68))
                .andExpect(jsonPath("$.schedule[0].closingBalance").value(24077.74))
                .andExpect(jsonPath("$.schedule[23].sequence").value(24))
                .andExpect(jsonPath("$.schedule[23].principal").value(1170.54))
                .andExpect(jsonPath("$.schedule[23].interest").value(12.19))
                .andExpect(jsonPath("$.schedule[23].total").value(1182.73))
                .andExpect(jsonPath("$.schedule[23].closingBalance").value(0.00))
                .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode schedule = body.get("schedule");
        BigDecimal principalSum = new BigDecimal("0.00");
        for (int i = 0; i < schedule.size(); i++) {
            JsonNode row = schedule.get(i);
            assertEquals(i + 1, row.get("sequence").asInt());
            BigDecimal closing = new BigDecimal(row.get("closingBalance").asText());
            assertTrue(closing.signum() >= 0);
            principalSum = principalSum.add(new BigDecimal(row.get("principal").asText()));
        }
        assertEquals(0, new BigDecimal("25000.00").compareTo(principalSum));
    }

    @Test
    void zeroRateApprovalReturnsZeroInterestAndFinalInstalmentAdjustment() throws Exception {
        String loanId = approveExampleLoan("1000.00", 3, "0.00", LocalDate.now().plusDays(5));

        mockMvc.perform(get("/api/loans/{id}", loanId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyInstalment").value(333.33))
                .andExpect(jsonPath("$.totalPayable").value(1000.00))
                .andExpect(jsonPath("$.totalInterest").value(0.00))
                .andExpect(jsonPath("$.schedule", hasSize(3)))
                .andExpect(jsonPath("$.schedule[0].interest").value(0.00))
                .andExpect(jsonPath("$.schedule[2].principal").value(333.34))
                .andExpect(jsonPath("$.schedule[2].total").value(333.34))
                .andExpect(jsonPath("$.schedule[2].closingBalance").value(0.00));
    }

    @Test
    void getUnknownLoanReturns404() throws Exception {
        mockMvc.perform(get("/api/loans/{id}", "11111111-1111-1111-1111-111111111111"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value(containsString("Loan not found: 11111111-1111-1111-1111-111111111111")));
    }

    @Test
    void loanResourceIsReadOnly() throws Exception {
        String loanId = approveExampleLoan("25000.00", 24, "12.50", LocalDate.now().plusDays(10));

        mockMvc.perform(put("/api/loans/{id}", loanId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"principal": 1.00}
                                """))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));

        mockMvc.perform(delete("/api/loans/{id}", loanId))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));

        mockMvc.perform(get("/api/loans/{id}", loanId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.principal").value(25000.00));
    }

    private String approveExampleLoan(
            String amount, int termMonths, String rate, LocalDate firstDueDate) throws Exception {
        UUID borrowerId = persistBorrower("loan-reader@example.com");
        String applicationId = createApplication(borrowerId, amount, termMonths);

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isOk());

        MvcResult approved = mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "reviewerId": "officer-1",
                                  "annualInterestRate": %s,
                                  "firstDueDate": "%s",
                                  "note": "Affordable"
                                }
                                """.formatted(rate, firstDueDate)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/loans/")))
                .andReturn();

        JsonNode body = objectMapper.readTree(approved.getResponse().getContentAsString());
        return body.get("loanId").asText();
    }

    private UUID persistBorrower(String email) {
        Borrower borrower = new Borrower(
                "Ada",
                "Lovelace",
                email,
                "+44 20 7946 0958",
                LocalDate.of(1990, 1, 1),
                new BigDecimal("120000.00"),
                BorrowerStatus.ACTIVE);
        return borrowerRepository.save(borrower).getId();
    }

    private String createApplication(UUID borrowerId, String amount, int termMonths) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/loan-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowerId": "%s",
                                  "requestedAmount": %s,
                                  "termMonths": %d,
                                  "purpose": "Home renovation",
                                  "status": "SUBMITTED"
                                }
                                """.formatted(borrowerId, amount, termMonths)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("id").asText();
    }
}
