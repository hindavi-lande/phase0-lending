package com.example.lending.loanapplication;

import com.example.lending.borrower.Borrower;
import com.example.lending.borrower.BorrowerService;
import com.example.lending.common.ConflictException;
import com.example.lending.common.ResourceNotFoundException;
import com.example.lending.loan.LoanService;
import com.example.lending.loan.dto.LoanResponse;
import com.example.lending.loanapplication.dto.ApproveLoanRequest;
import com.example.lending.loanapplication.dto.LoanApplicationRequest;
import com.example.lending.loanapplication.dto.LoanApplicationResponse;
import com.example.lending.loanapplication.dto.RejectLoanRequest;
import com.example.lending.loanapplication.dto.StartReviewRequest;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class LoanApplicationService {

    private final LoanApplicationRepository loanApplicationRepository;
    private final BorrowerService borrowerService;
    private final LoanService loanService;

    public LoanApplicationService(
            LoanApplicationRepository loanApplicationRepository,
            BorrowerService borrowerService,
            LoanService loanService) {
        this.loanApplicationRepository = loanApplicationRepository;
        this.borrowerService = borrowerService;
        this.loanService = loanService;
    }

    public LoanApplicationResponse create(LoanApplicationRequest request) {
        Borrower borrower = borrowerService.findOrThrow(request.borrowerId());

        LoanApplication application = new LoanApplication(
                borrower,
                request.requestedAmount(),
                request.termMonths(),
                request.purpose(),
                request.status());

        return LoanApplicationResponse.from(loanApplicationRepository.save(application));
    }

    @Transactional(readOnly = true)
    public LoanApplicationResponse getById(UUID id) {
        return LoanApplicationResponse.from(findOrThrow(id));
    }

    @Transactional(readOnly = true)
    public List<LoanApplicationResponse> list(UUID borrowerId) {
        List<LoanApplication> applications = borrowerId == null
                ? loanApplicationRepository.findAll()
                : loanApplicationRepository.findAllByBorrower_Id(borrowerId);

        return applications.stream().map(LoanApplicationResponse::from).toList();
    }

    public LoanApplicationResponse update(UUID id, LoanApplicationRequest request) {
        LoanApplication application = findForUpdateOrThrow(id);

        if (application.isDecided()) {
            throw new ConflictException("Decided applications cannot be modified");
        }
        if (application.getStatus() != request.status()) {
            throw new ConflictException(
                    "Application status cannot change from " + application.getStatus() + " to " + request.status());
        }

        Borrower borrower = borrowerService.findOrThrow(request.borrowerId());

        application.setBorrower(borrower);
        application.setRequestedAmount(request.requestedAmount());
        application.setTermMonths(request.termMonths());
        application.setPurpose(request.purpose());

        return LoanApplicationResponse.from(loanApplicationRepository.save(application));
    }

    public LoanApplicationResponse startReview(UUID id, StartReviewRequest request) {
        LoanApplication application = findForUpdateOrThrow(id);

        if (application.getStatus() != LoanApplicationStatus.SUBMITTED) {
            throw new ConflictException(
                    "Application status cannot change from " + application.getStatus() + " to UNDER_REVIEW");
        }

        application.startReview(request.reviewerId());
        return LoanApplicationResponse.from(loanApplicationRepository.save(application));
    }

    public LoanResponse approve(UUID id, ApproveLoanRequest request) {
        LoanApplication application = findForUpdateOrThrow(id);

        if (application.getStatus() == LoanApplicationStatus.APPROVED) {
            throw new ConflictException("Application has already been decided");
        }
        if (application.getStatus() != LoanApplicationStatus.UNDER_REVIEW) {
            throw new ConflictException(
                    "Application status cannot change from " + application.getStatus() + " to APPROVED");
        }

        LoanResponse loan = loanService.createApprovedLoan(
                application, request.annualInterestRate(), request.firstDueDate());

        application.approve(request.reviewerId(), request.note());
        loanApplicationRepository.save(application);

        return loan;
    }

    public LoanApplicationResponse reject(UUID id, RejectLoanRequest request) {
        LoanApplication application = findForUpdateOrThrow(id);

        if (application.getStatus() != LoanApplicationStatus.UNDER_REVIEW) {
            throw new ConflictException(
                    "Application status cannot change from " + application.getStatus() + " to REJECTED");
        }

        application.reject(request.reviewerId(), request.reason());
        return LoanApplicationResponse.from(loanApplicationRepository.save(application));
    }

    public void delete(UUID id) {
        loanApplicationRepository.delete(findOrThrow(id));
    }

    private LoanApplication findOrThrow(UUID id) {
        return loanApplicationRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Loan application not found: " + id));
    }

    private LoanApplication findForUpdateOrThrow(UUID id) {
        return loanApplicationRepository
                .findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Loan application not found: " + id));
    }
}
