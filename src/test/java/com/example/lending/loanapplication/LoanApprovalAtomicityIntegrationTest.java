package com.example.lending.loanapplication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.example.lending.borrower.Borrower;
import com.example.lending.borrower.BorrowerRepository;
import com.example.lending.borrower.BorrowerStatus;
import com.example.lending.loan.InstallmentRepository;
import com.example.lending.loan.LoanRepository;
import com.example.lending.loanapplication.dto.ApproveLoanRequest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:lending-atomicity;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;LOCK_TIMEOUT=10000"
})
class LoanApprovalAtomicityIntegrationTest {

    @Autowired
    private BorrowerRepository borrowerRepository;

    @Autowired
    private LoanApplicationRepository loanApplicationRepository;

    @Autowired
    private LoanRepository loanRepository;

    @MockitoSpyBean
    private InstallmentRepository installmentRepository;

    @Autowired
    private LoanApplicationService loanApplicationService;

    @BeforeEach
    void clean() {
        installmentRepository.deleteAll();
        loanRepository.deleteAll();
        loanApplicationRepository.deleteAll();
        borrowerRepository.deleteAll();
    }

    @Test
    void installmentPersistenceFailureRollsBackApprovalAtomically() {
        Borrower borrower = borrowerRepository.save(new Borrower(
                "Ada",
                "Lovelace",
                "atomicity@example.com",
                "+44 20 7946 0958",
                LocalDate.of(1990, 1, 1),
                new BigDecimal("120000.00"),
                BorrowerStatus.ACTIVE));

        LoanApplication application = new LoanApplication(
                borrower,
                new BigDecimal("25000.00"),
                24,
                "Home renovation",
                LoanApplicationStatus.SUBMITTED);
        application.startReview("officer-1");
        LoanApplication saved = loanApplicationRepository.save(application);

        UUID applicationId = saved.getId();
        LocalDate firstDueDate = LocalDate.now().plusDays(10);

        doThrow(new IllegalStateException("Simulated schedule persistence failure"))
                .when(installmentRepository)
                .saveAll(any());

        ApproveLoanRequest request = new ApproveLoanRequest(
                "officer-1", new BigDecimal("12.50"), firstDueDate, "Affordable");

        assertThrows(
                IllegalStateException.class,
                () -> loanApplicationService.approve(applicationId, request));

        LoanApplication persisted = loanApplicationRepository.findById(applicationId).orElseThrow();
        assertEquals(LoanApplicationStatus.UNDER_REVIEW, persisted.getStatus());
        assertEquals(0L, loanRepository.count());
        assertEquals(0L, installmentRepository.count());
    }
}
