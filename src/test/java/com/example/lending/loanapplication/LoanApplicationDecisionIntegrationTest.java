package com.example.lending.loanapplication;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.lending.borrower.Borrower;
import com.example.lending.borrower.BorrowerRepository;
import com.example.lending.borrower.BorrowerStatus;
import com.example.lending.loan.InstallmentRepository;
import com.example.lending.loan.Loan;
import com.example.lending.loan.LoanRepository;
import com.example.lending.loan.LoanStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:lending-decision;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;LOCK_TIMEOUT=10000"
})
class LoanApplicationDecisionIntegrationTest {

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
    void startReviewRecordsReviewerAndReviewedAt() throws Exception {
        UUID borrowerId = persistBorrower("review@example.com");
        String applicationId = createApplication(borrowerId, "25000.00", 24);

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"))
                .andExpect(jsonPath("$.reviewerId").value("officer-1"))
                .andExpect(jsonPath("$.reviewedAt").exists());

        mockMvc.perform(get("/api/loan-applications/{id}", applicationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNDER_REVIEW"))
                .andExpect(jsonPath("$.reviewerId").value("officer-1"))
                .andExpect(jsonPath("$.reviewedAt").exists());

        LoanApplication persisted =
                loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
        assertEquals(LoanApplicationStatus.UNDER_REVIEW, persisted.getStatus());
        assertEquals("officer-1", persisted.getReviewerId());
        assertNotNull(persisted.getReviewedAt());
        assertNull(persisted.getDecidedAt());
    }

    @Test
    void approveCreatesLoanScheduleAndDecisionMetadata() throws Exception {
        UUID borrowerId = persistBorrower("approve@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "25000.00", 24);
        LocalDate firstDueDate = LocalDate.now().plusDays(10);

        MvcResult approved = mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-2", "12.50", firstDueDate, "Approved after review")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/api/loans/")))
                .andExpect(jsonPath("$.applicationId").value(applicationId))
                .andExpect(jsonPath("$.principal").value(25000.00))
                .andExpect(jsonPath("$.annualInterestRate").value(12.50))
                .andExpect(jsonPath("$.termMonths").value(24))
                .andExpect(jsonPath("$.monthlyInstalment").value(1182.68))
                .andExpect(jsonPath("$.totalPayable").value(28384.37))
                .andExpect(jsonPath("$.totalInterest").value(3384.37))
                .andExpect(jsonPath("$.firstDueDate").value(firstDueDate.toString()))
                .andExpect(jsonPath("$.maturityDate").value(firstDueDate.plusMonths(23).toString()))
                .andExpect(jsonPath("$.status").value("PENDING_DISBURSEMENT"))
                .andExpect(jsonPath("$.schedule", hasSize(24)))
                .andExpect(jsonPath("$.schedule[0].sequence").value(1))
                .andExpect(jsonPath("$.schedule[23].sequence").value(24))
                .andExpect(jsonPath("$.schedule[23].total").value(1182.73))
                .andExpect(jsonPath("$.schedule[23].closingBalance").value(0.00))
                .andReturn();

        String loanId = objectMapper.readTree(approved.getResponse().getContentAsString())
                .get("loanId")
                .asText();
        assertEquals("/api/loans/" + loanId, approved.getResponse().getHeader("Location"));

        mockMvc.perform(get("/api/loan-applications/{id}", applicationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.reviewerId").value("officer-2"))
                .andExpect(jsonPath("$.reviewedAt").exists())
                .andExpect(jsonPath("$.decidedAt").exists())
                .andExpect(jsonPath("$.note").value("Approved after review"));

        LoanApplication persisted =
                loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
        assertEquals(LoanApplicationStatus.APPROVED, persisted.getStatus());
        assertEquals("officer-2", persisted.getReviewerId());
        assertNotNull(persisted.getReviewedAt());
        assertNotNull(persisted.getDecidedAt());
        assertEquals("Approved after review", persisted.getNote());
        assertNull(persisted.getReason());

        assertEquals(1L, loanRepository.count());
        assertEquals(24L, installmentRepository.count());
        Loan loan = loanRepository.findById(UUID.fromString(loanId)).orElseThrow();
        assertEquals(LoanStatus.PENDING_DISBURSEMENT, loan.getStatus());
        assertEquals(0, new BigDecimal("28384.37").compareTo(loan.getTotalPayable()));
        assertEquals(24, installmentRepository
                .findAllByLoan_IdOrderBySequenceAsc(UUID.fromString(loanId))
                .size());
    }

    @Test
    void rejectStoresReasonAndCreatesNoLoan() throws Exception {
        UUID borrowerId = persistBorrower("reject@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "25000.00", 24);

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-3", "Insufficient verified income")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reviewerId").value("officer-3"))
                .andExpect(jsonPath("$.decidedAt").exists())
                .andExpect(jsonPath("$.reason").value("Insufficient verified income"));

        mockMvc.perform(get("/api/loan-applications/{id}", applicationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reason").value("Insufficient verified income"));

        LoanApplication persisted =
                loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
        assertEquals(LoanApplicationStatus.REJECTED, persisted.getStatus());
        assertEquals("officer-3", persisted.getReviewerId());
        assertEquals("Insufficient verified income", persisted.getReason());
        assertNotNull(persisted.getDecidedAt());
        assertNotNull(persisted.getReviewedAt());
        assertNull(persisted.getNote());
        assertEquals(0L, loanRepository.count());
        assertEquals(0L, installmentRepository.count());
    }

    @Test
    void approvalAcceptsInclusiveRateAndDueDateBoundaries() throws Exception {
        UUID borrowerId = persistBorrower("boundary@example.com");

        String upperId = createUnderReviewApplication(borrowerId, "5000.00", 12);
        mockMvc.perform(post("/api/loan-applications/{id}/approve", upperId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "36.00", LocalDate.now().plusDays(90), null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.annualInterestRate").value(36.00));

        String lowerId = createUnderReviewApplication(borrowerId, "5000.00", 12);
        mockMvc.perform(post("/api/loan-applications/{id}/approve", lowerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "0.00", LocalDate.now().plusDays(1), null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.annualInterestRate").value(0.00));

        assertEquals(2L, loanRepository.count());
    }

    @Test
    void decisionBoundaryLengthsAreAccepted() throws Exception {
        UUID borrowerId = persistBorrower("lengths@example.com");
        String applicationId = createApplication(borrowerId, "5000.00", 12);
        String maxReviewer = "r".repeat(100);

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerId\": \"" + maxReviewer + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewerId").value(maxReviewer));

        String maxNote = "n".repeat(200);
        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "5.00", LocalDate.now().plusDays(5), maxNote)))
                .andExpect(status().isCreated());

        LoanApplication approved =
                loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
        assertEquals(maxNote, approved.getNote());

        String secondId = createUnderReviewApplication(borrowerId, "5000.00", 12);
        String maxReason = "x".repeat(200);
        mockMvc.perform(post("/api/loan-applications/{id}/reject", secondId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", maxReason)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value(maxReason));
    }

    @Test
    void reviewValidationNamesReviewerId() throws Exception {
        UUID borrowerId = persistBorrower("review-validation@example.com");
        String applicationId = createApplication(borrowerId, "5000.00", 12);

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.reviewerId").value("reviewerId is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "   "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reviewerId").value("reviewerId is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerId\": \"" + "r".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reviewerId")
                        .value("reviewerId must be at most 100 characters"));
    }

    @Test
    void approveValidationNamesInvalidFields() throws Exception {
        UUID borrowerId = persistBorrower("approve-validation@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "5000.00", 12);
        LocalDate validDueDate = LocalDate.now().plusDays(10);

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"annualInterestRate\": 10.00, \"firstDueDate\": \"" + validDueDate + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reviewerId").value("reviewerId is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson(" ", "10.00", validDueDate, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reviewerId").value("reviewerId is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "36.01", validDueDate, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.annualInterestRate")
                        .value("annualInterestRate must be between 0 and 36"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "-0.01", validDueDate, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.annualInterestRate")
                        .value("annualInterestRate must be between 0 and 36"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerId\": \"officer-1\", \"firstDueDate\": \"" + validDueDate + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.annualInterestRate")
                        .value("annualInterestRate is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", LocalDate.now(), null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.firstDueDate")
                        .value("firstDueDate must be between 1 and 90 days from today"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", LocalDate.now().plusDays(91), null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.firstDueDate")
                        .value("firstDueDate must be between 1 and 90 days from today"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerId\": \"officer-1\", \"annualInterestRate\": 10.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.firstDueDate").value("firstDueDate is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", validDueDate, "n".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.note")
                        .value("note must be at most 200 characters"));

        LoanApplication persisted =
                loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
        assertEquals(LoanApplicationStatus.UNDER_REVIEW, persisted.getStatus());
        assertEquals(0L, loanRepository.count());
        assertEquals(0L, installmentRepository.count());
    }

    @Test
    void rejectValidationNamesInvalidFields() throws Exception {
        UUID borrowerId = persistBorrower("reject-validation@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "5000.00", 12);

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerId\": \"officer-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reason").value("reason is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", " ")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reason").value("reason is required"));

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "r".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reason")
                        .value("reason must be at most 200 characters"));

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Insufficient income\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reviewerId").value("reviewerId is required"));

        LoanApplication persisted =
                loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
        assertEquals(LoanApplicationStatus.UNDER_REVIEW, persisted.getStatus());
    }

    @Test
    void invalidStatusTransitionsReturnConflictWithExactMessage() throws Exception {
        UUID borrowerId = persistBorrower("transitions@example.com");
        String applicationId = createApplication(borrowerId, "5000.00", 12);
        LocalDate dueDate = LocalDate.now().plusDays(10);

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", dueDate, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from SUBMITTED to APPROVED"));

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from SUBMITTED to REJECTED"));

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from UNDER_REVIEW to UNDER_REVIEW"));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", dueDate, null)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from APPROVED to REJECTED"));

        mockMvc.perform(post("/api/loan-applications/{id}/review", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from APPROVED to UNDER_REVIEW"));

        String rejectedId = createUnderReviewApplication(borrowerId, "5000.00", 12);
        mockMvc.perform(post("/api/loan-applications/{id}/reject", rejectedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/loan-applications/{id}/approve", rejectedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", dueDate, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from REJECTED to APPROVED"));

        mockMvc.perform(post("/api/loan-applications/{id}/review", rejectedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from REJECTED to UNDER_REVIEW"));

        mockMvc.perform(post("/api/loan-applications/{id}/reject", rejectedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from REJECTED to REJECTED"));
    }

    @Test
    void secondApprovalReturns409AndKeepsSingleLoan() throws Exception {
        UUID borrowerId = persistBorrower("second-approval@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "25000.00", 24);
        String body = approveJson("officer-1", "12.50", LocalDate.now().plusDays(10), null);

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Application has already been decided"));

        assertEquals(1L, loanRepository.count());
        assertEquals(24L, installmentRepository.count());
    }

    @Test
    void approvalOnRejectedApplicationReturnsTransitionConflict() throws Exception {
        UUID borrowerId = persistBorrower("rejected-approve@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "5000.00", 12);

        mockMvc.perform(post("/api/loan-applications/{id}/reject", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", LocalDate.now().plusDays(10), null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from REJECTED to APPROVED"));

        assertEquals(0L, loanRepository.count());
    }

    @Test
    void updateCannotChangeStatusAndPreservesSameStatusBehaviour() throws Exception {
        UUID adaId = persistBorrower("update-ada@example.com");
        UUID graceId = persistBorrower("update-grace@example.com");
        String applicationId = createApplication(adaId, "25000.00", 24);

        mockMvc.perform(put("/api/loan-applications/{id}", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applicationJson(graceId, "18000.00", 18, "Wedding", "SUBMITTED")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.borrowerId").value(graceId.toString()))
                .andExpect(jsonPath("$.requestedAmount").value(18000.00))
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        mockMvc.perform(put("/api/loan-applications/{id}", applicationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applicationJson(adaId, "25000.00", 24, "Home renovation", "UNDER_REVIEW")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message")
                        .value("Application status cannot change from SUBMITTED to UNDER_REVIEW"));

        mockMvc.perform(get("/api/loan-applications/{id}", applicationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.requestedAmount").value(18000.00));
    }

    @Test
    void updateOnApprovedOrRejectedApplicationReturns409() throws Exception {
        UUID borrowerId = persistBorrower("decided-update@example.com");
        String approvedId = createUnderReviewApplication(borrowerId, "25000.00", 24);

        mockMvc.perform(post("/api/loan-applications/{id}/approve", approvedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "12.50", LocalDate.now().plusDays(10), null)))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/loan-applications/{id}", approvedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applicationJson(borrowerId, "30000.00", 36, "Changed", "APPROVED")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Decided applications cannot be modified"));

        String rejectedId = createUnderReviewApplication(borrowerId, "15000.00", 12);
        mockMvc.perform(post("/api/loan-applications/{id}/reject", rejectedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/loan-applications/{id}", rejectedId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applicationJson(borrowerId, "30000.00", 36, "Changed", "REJECTED")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Decided applications cannot be modified"));

        mockMvc.perform(get("/api/loan-applications/{id}", approvedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedAmount").value(25000.00));
    }

    @Test
    void unknownApplicationOperationsReturn404() throws Exception {
        String unknownId = "11111111-1111-1111-1111-111111111111";

        mockMvc.perform(post("/api/loan-applications/{id}/review", unknownId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("Loan application not found")));

        mockMvc.perform(post("/api/loan-applications/{id}/approve", unknownId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(approveJson("officer-1", "10.00", LocalDate.now().plusDays(10), null)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("Loan application not found")));

        mockMvc.perform(post("/api/loan-applications/{id}/reject", unknownId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rejectJson("officer-1", "Insufficient income")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("Loan application not found")));
    }

    @Test
    void concurrentApprovalProducesOneLoanAndOneConflict() throws Exception {
        UUID borrowerId = persistBorrower("concurrent@example.com");
        String applicationId = createUnderReviewApplication(borrowerId, "25000.00", 24);
        String body = approveJson("officer-1", "12.50", LocalDate.now().plusDays(10), null);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> approval = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post("/api/loan-applications/{id}/approve", applicationId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andReturn();
        };

        try {
            Future<MvcResult> first = executor.submit(approval);
            Future<MvcResult> second = executor.submit(approval);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            List<MvcResult> results = List.of(
                    first.get(20, TimeUnit.SECONDS),
                    second.get(20, TimeUnit.SECONDS));

            long createdCount = results.stream()
                    .filter(result -> result.getResponse().getStatus() == 201)
                    .count();
            long conflictCount = results.stream()
                    .filter(result -> result.getResponse().getStatus() == 409)
                    .count();
            assertEquals(1, createdCount);
            assertEquals(1, conflictCount);

            MvcResult conflict = results.stream()
                    .filter(result -> result.getResponse().getStatus() == 409)
                    .findFirst()
                    .orElseThrow();
            JsonNode error = objectMapper.readTree(conflict.getResponse().getContentAsString());
            assertEquals("Application has already been decided", error.get("message").asText());

            assertEquals(1L, loanRepository.count());
            assertEquals(24L, installmentRepository.count());
            LoanApplication persisted =
                    loanApplicationRepository.findById(UUID.fromString(applicationId)).orElseThrow();
            assertEquals(LoanApplicationStatus.APPROVED, persisted.getStatus());
        } finally {
            executor.shutdownNow();
        }
    }

    private String createUnderReviewApplication(UUID borrowerId, String amount, int termMonths)
            throws Exception {
        String id = createApplication(borrowerId, amount, termMonths);
        mockMvc.perform(post("/api/loan-applications/{id}/review", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reviewerId": "officer-1"}
                                """))
                .andExpect(status().isOk());
        return id;
    }

    private String createApplication(UUID borrowerId, String amount, int termMonths) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/loan-applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(applicationJson(borrowerId, amount, termMonths, "Home renovation", "SUBMITTED")))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("id").asText();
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

    private static String applicationJson(
            UUID borrowerId, String amount, int term, String purpose, String status) {
        return """
                {
                  "borrowerId": "%s",
                  "requestedAmount": %s,
                  "termMonths": %d,
                  "purpose": "%s",
                  "status": "%s"
                }
                """.formatted(borrowerId, amount, term, purpose, status);
    }

    private static String approveJson(
            String reviewerId, String rate, LocalDate firstDueDate, String note) {
        String noteField = note == null ? "" : ", \"note\": \"" + note + "\"";
        return """
                {
                  "reviewerId": "%s",
                  "annualInterestRate": %s,
                  "firstDueDate": "%s"%s
                }
                """.formatted(reviewerId, rate, firstDueDate, noteField);
    }

    private static String rejectJson(String reviewerId, String reason) {
        return """
                {
                  "reviewerId": "%s",
                  "reason": "%s"
                }
                """.formatted(reviewerId, reason);
    }
}
