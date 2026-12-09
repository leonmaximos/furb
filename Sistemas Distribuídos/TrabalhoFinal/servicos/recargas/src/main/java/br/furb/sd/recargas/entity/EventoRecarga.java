package br.furb.sd.recargas.entity;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Linha do histórico da Saga (transições, compensações, respostas tardias). */
@Entity
@Table(name = "evento_recarga")
public class EventoRecarga {

    public static final String TRANSICAO = "TRANSICAO";
    public static final String COMPENSACAO = "COMPENSACAO";
    public static final String COMPENSACAO_CONFIRMADA = "COMPENSACAO_CONFIRMADA";
    public static final String RESPOSTA_TARDIA = "RESPOSTA_TARDIA";
    public static final String INFO = "INFO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "recarga_id")
    private UUID recargaId;
    private String tipo;
    private String status;
    private String descricao;
    @Column(name = "criado_em")
    private Instant criadoEm;

    protected EventoRecarga() {
    }

    public EventoRecarga(UUID recargaId, String tipo, StatusRecarga status, String descricao) {
        this.recargaId = recargaId;
        this.tipo = tipo;
        this.status = status.name();
        this.descricao = descricao.length() > 400 ? descricao.substring(0, 400) : descricao;
        this.criadoEm = Instant.now();
    }

    public Long getId() { return id; }
    public UUID getRecargaId() { return recargaId; }
    public String getTipo() { return tipo; }
    public String getStatus() { return status; }
    public String getDescricao() { return descricao; }
    public Instant getCriadoEm() { return criadoEm; }
}
