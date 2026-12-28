package com.stablecoin.payments.ledger;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts entries to the ledger. This is the only code that writes ledger
 * tables.
 *
 * <p>{@link #post} joins the caller's transaction when there is one, so a
 * payment change, its ledger entry and its outbox row commit together or
 * not at all (design doc 3.4).
 */
@Service
public class Ledger {

    private final JdbcClient jdbc;

    public Ledger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public PostedEntry post(LedgerPosting posting) {
        // Takes the next position and holds the head row's lock until commit,
        // so postings get consecutive seqs in the order they commit.
        long seq = jdbc.sql("UPDATE ledger_head SET last_seq = last_seq + 1 RETURNING last_seq")
                .query(Long.class)
                .single();

        ChainTransferRef t = posting.transfer();
        UUID entryId = jdbc.sql("""
                INSERT INTO ledger_entry (seq, kind, payment_id, chain, tx_hash, log_index, block_number)
                VALUES (:seq, :kind::ledger_entry_kind, :payment, :chain::chain, :tx, :log, :block)
                RETURNING id
                """)
                .param("seq", seq)
                .param("kind", posting.kind().dbValue())
                .param("payment", posting.paymentId())
                .param("chain", t == null ? null : t.chain().name().toLowerCase(Locale.ROOT))
                .param("tx", t == null ? null : t.txHash())
                .param("log", t == null ? null : t.logIndex())
                .param("block", t == null ? null : t.blockNumber())
                .query(UUID.class)
                .single();

        List<LedgerLine> lines = posting.lines();
        for (int i = 0; i < lines.size(); i++) {
            LedgerLine line = lines.get(i);
            jdbc.sql("""
                    INSERT INTO ledger_line (entry_id, entry_seq, line_no, account_id, side, amount)
                    VALUES (:entry, :seq, :no, :account, :side::entry_side, :amount)
                    """)
                    .param("entry", entryId)
                    .param("seq", seq)
                    .param("no", i + 1)
                    .param("account", line.accountId())
                    .param("side", line.side().dbValue())
                    .param("amount", new BigDecimal(line.amount()))
                    .update();
        }
        return new PostedEntry(entryId, seq);
    }
}
