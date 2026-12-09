package br.furb.sd.estacoes.entity;

public enum StatusReserva {
    /** Carregador e potência alocados para a operação. */
    ATIVA,
    /** Pedido de reserva recusado (sem carregador compatível ou sem capacidade). */
    RECUSADA,
    /** Reserva desfeita por compensação (pagamento recusado, expiração, cancelamento). */
    LIBERADA,
    /** Recarga terminou normalmente e os recursos foram devolvidos. */
    CONCLUIDA
}
