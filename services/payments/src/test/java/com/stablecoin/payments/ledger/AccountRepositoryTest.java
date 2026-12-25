package com.stablecoin.payments.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.stablecoin.payments.TestDatabase;
import com.stablecoin.payments.domain.SettlementChain;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestDatabase.class)
class AccountRepositoryTest {

    @Autowired
    AccountRepository accounts;

    @Autowired
    JdbcClient jdbc;

    private UUID newCustomer() {
        return jdbc.sql("INSERT INTO customer (name) VALUES ('Test customer') RETURNING id")
                .query(UUID.class)
                .single();
    }

    private int countAccounts(String where) {
        return jdbc.sql("SELECT count(*) FROM account WHERE " + where).query(Integer.class).single();
    }

    // What exists from day one

    @Test
    void platformAccountsExistFromTheStart() {
        assertThat(countAccounts("kind = 'fee_revenue'")).isEqualTo(1);
        assertThat(countAccounts("kind = 'suspense'")).isEqualTo(1);
        assertThat(countAccounts("kind = 'platform_wallet'")).isEqualTo(SettlementChain.values().length);
    }

    @Test
    void eachChainHasItsOwnWallet() {
        Set<UUID> wallets = new HashSet<>();
        for (SettlementChain chain : SettlementChain.values()) {
            wallets.add(accounts.platformWallet(chain));
        }
        assertThat(wallets).hasSize(SettlementChain.values().length);
        assertThat(accounts.feeRevenue()).isNotEqualTo(accounts.suspense());
    }

    // Opening a customer's accounts

    @Test
    void openingGivesTheCustomerABalanceAndAHeldAccount() {
        UUID customer = newCustomer();

        CustomerAccounts opened = accounts.openCustomerAccounts(customer);

        assertThat(opened.balance()).isNotEqualTo(opened.payoutsHeld());
        assertThat(countAccounts("customer_id = '" + customer + "'")).isEqualTo(2);
    }

    @Test
    void openingTwiceReturnsTheSameAccounts() {
        UUID customer = newCustomer();

        CustomerAccounts first = accounts.openCustomerAccounts(customer);
        CustomerAccounts second = accounts.openCustomerAccounts(customer);

        assertThat(second).isEqualTo(first);
        assertThat(countAccounts("customer_id = '" + customer + "'")).isEqualTo(2);
    }

    @Test
    void openingAtTheSameTimeStillGivesOneSetOfAccounts() throws Exception {
        UUID customer = newCustomer();
        List<Callable<CustomerAccounts>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(() -> accounts.openCustomerAccounts(customer));
        }

        Set<CustomerAccounts> results = new HashSet<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(10)) {
            for (Future<CustomerAccounts> f : pool.invokeAll(calls)) {
                results.add(f.get());
            }
        }

        assertThat(results).hasSize(1);
        assertThat(countAccounts("customer_id = '" + customer + "'")).isEqualTo(2);
    }

    // What the database refuses, even if code bypasses the repository

    @Test
    void databaseRefusesASecondSuspenseAccount() {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO account (kind) VALUES ('suspense')").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("account_one_per_owner");
    }

    @Test
    void databaseRefusesACustomerAccountWithoutACustomer() {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO account (kind) VALUES ('customer_balance')").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("account_owner_matches_kind");
    }

    @Test
    void databaseRefusesAWalletWithoutAChain() {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO account (kind) VALUES ('platform_wallet')").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("account_owner_matches_kind");
    }

    @Test
    void databaseRefusesACustomerAccountTiedToAChain() {
        UUID customer = newCustomer();
        assertThatThrownBy(() -> jdbc.sql("""
                        INSERT INTO account (kind, customer_id, chain)
                        VALUES ('customer_balance', :c, 'sepolia')
                        """)
                        .param("c", customer)
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("account_owner_matches_kind");
    }

    @Test
    void databaseRefusesAnAccountForACustomerWhoDoesNotExist() {
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO account (kind, customer_id) VALUES ('customer_balance', :c)")
                        .param("c", UUID.randomUUID())
                        .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // Plain Java: the debit/credit rule the ledger will rely on

    @Test
    void onlyWalletsGrowWithDebits() {
        assertThat(AccountKind.PLATFORM_WALLET.category().growsWithDebits()).isTrue();
        assertThat(AccountKind.CUSTOMER_BALANCE.category().growsWithDebits()).isFalse();
        assertThat(AccountKind.PAYOUTS_HELD.category().growsWithDebits()).isFalse();
        assertThat(AccountKind.FEE_REVENUE.category().growsWithDebits()).isFalse();
        assertThat(AccountKind.SUSPENSE.category().growsWithDebits()).isFalse();
    }
}
