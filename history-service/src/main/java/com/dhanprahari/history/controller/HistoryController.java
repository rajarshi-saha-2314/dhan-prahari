package com.dhanprahari.history.controller;

import com.dhanprahari.history.repository.TransactionHistoryRepository;
import com.dhanprahari.history.repository.TransactionHistoryRepository.AccountTxn;
import com.dhanprahari.history.repository.TransactionHistoryRepository.MerchantTxn;
import com.dhanprahari.history.repository.TransactionHistoryRepository.Page;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Statement and merchant views. Paging is token-based ({@code nextPageToken} → {@code pageToken}).
 * <pre>
 *   GET /accounts/{accountId}/transactions?month=2026-11&pageSize=20&pageToken=...
 *   GET /merchants/{merchantId}/transactions?date=2026-11-30&pageSize=20&pageToken=...
 * </pre>
 */
@RestController
public class HistoryController {

    private final TransactionHistoryRepository repository;
    private final ZoneId zone;

    public HistoryController(TransactionHistoryRepository repository, @Value("${history.zone}") ZoneId zone) {
        this.repository = repository;
        this.zone = zone;
    }

    @GetMapping("/accounts/{accountId}/transactions")
    public Page<AccountTxn> statement(@PathVariable String accountId,
                                      @RequestParam(required = false) YearMonth month,
                                      @RequestParam(defaultValue = "20") int pageSize,
                                      @RequestParam(required = false) String pageToken) {
        return repository.findByAccount(accountId, month != null ? month : YearMonth.now(zone),
                checkedPageSize(pageSize), pageToken);
    }

    @GetMapping("/merchants/{merchantId}/transactions")
    public Page<MerchantTxn> merchant(@PathVariable String merchantId,
                                      @RequestParam(required = false) LocalDate date,
                                      @RequestParam(defaultValue = "20") int pageSize,
                                      @RequestParam(required = false) String pageToken) {
        return repository.findByMerchant(merchantId, date != null ? date : LocalDate.now(zone),
                checkedPageSize(pageSize), pageToken);
    }

    private static int checkedPageSize(int pageSize) {
        if (pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pageSize must be 1..100");
        }
        return pageSize;
    }
}
