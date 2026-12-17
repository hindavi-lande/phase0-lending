package com.example.lending.loan;

import com.example.lending.common.ConflictException;
import com.example.lending.common.ResourceNotFoundException;
import com.example.lending.loan.dto.LoanResponse;
import com.example.lending.loanapplication.LoanApplication;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoanService {

    private final LoanRepository loanRepository;
    private final InstallmentRepository installmentRepository;
    private final RepaymentScheduleCalculator repaymentScheduleCalculator;

    public LoanService(
            LoanRepository loanRepository,
            InstallmentRepository installmentRepository,
            RepaymentScheduleCalculator repaymentScheduleCalculator) {
        this.loanRepository = loanRepository;
        this.installmentRepository = installmentRepository;
        this.repaymentScheduleCalculator = repaymentScheduleCalculator;
    }

    /**
     * Creates the approved loan and its full repayment schedule. The method joins the caller's
     * transaction so a failure while persisting any row rolls the whole approval back.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public LoanResponse createApprovedLoan(
            LoanApplication application,
            BigDecimal annualInterestRate,
            LocalDate firstDueDate) {
        if (loanRepository.existsByApplication_Id(application.getId())) {
            throw new ConflictException("Application has already been decided");
        }

        RepaymentSchedule schedule = repaymentScheduleCalculator.calculate(
                application.getRequestedAmount(),
                annualInterestRate,
                application.getTermMonths(),
                firstDueDate);

        Loan loan = new Loan(
                application,
                application.getRequestedAmount(),
                annualInterestRate,
                application.getTermMonths(),
                schedule.monthlyInstalment(),
                schedule.totalPayable(),
                schedule.totalInterest(),
                firstDueDate,
                schedule.maturityDate(),
                LoanStatus.PENDING_DISBURSEMENT);

        try {
            loanRepository.saveAndFlush(loan);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Application has already been decided");
        }

        List<Installment> installments = schedule.entries().stream()
                .map(entry -> new Installment(
                        loan,
                        entry.sequence(),
                        entry.dueDate(),
                        entry.openingBalance(),
                        entry.principal(),
                        entry.interest(),
                        entry.total(),
                        entry.closingBalance()))
                .toList();

        installmentRepository.saveAll(installments);
        installmentRepository.flush();

        return LoanResponse.from(loan, installments);
    }

    @Transactional(readOnly = true)
    public LoanResponse getById(UUID id) {
        Loan loan = loanRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Loan not found: " + id));
        List<Installment> installments = installmentRepository.findAllByLoan_IdOrderBySequenceAsc(id);
        return LoanResponse.from(loan, installments);
    }
}
