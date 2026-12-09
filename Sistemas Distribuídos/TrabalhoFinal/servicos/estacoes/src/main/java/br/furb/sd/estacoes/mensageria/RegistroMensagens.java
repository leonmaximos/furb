package br.furb.sd.estacoes.mensageria;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deduplicação persistente de mensagens (R1).
 *
 * O INSERT ocorre DENTRO da transação do efeito de negócio (propagation MANDATORY):
 * ou o messageId e o efeito são gravados juntos, ou nenhum dos dois é gravado.
 * Se duas réplicas recebem a mesma mensagem ao mesmo tempo, a segunda fica bloqueada
 * na chave primária até a primeira confirmar e então recebe "0 linhas" (duplicada).
 */
@Repository
public class RegistroMensagens {

    private final JdbcTemplate jdbc;
    private final String instancia;

    public RegistroMensagens(JdbcTemplate jdbc, @Value("${app.instancia}") String instancia) {
        this.jdbc = jdbc;
        this.instancia = instancia;
    }

    /** @return true se é a primeira vez que a mensagem é processada; false se é duplicada. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean registrarSeNova(String messageId, String tipo) {
        int linhas = jdbc.update("""
                INSERT INTO mensagem_processada (message_id, tipo, instancia)
                VALUES (?, ?, ?)
                ON CONFLICT (message_id) DO NOTHING
                """, messageId, tipo, instancia);
        return linhas == 1;
    }
}
