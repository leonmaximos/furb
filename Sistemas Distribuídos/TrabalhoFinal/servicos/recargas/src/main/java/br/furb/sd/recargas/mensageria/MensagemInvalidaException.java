package br.furb.sd.recargas.mensageria;

/**
 * Mensagem que nunca poderá ser processada (JSON malformado, campo obrigatório ausente,
 * tipo ou versão desconhecidos). O consumidor não a remove da fila: após o número máximo
 * de recebimentos, a redrive policy do SQS a move para a DLQ.
 */
public class MensagemInvalidaException extends RuntimeException {

    public MensagemInvalidaException(String mensagem) {
        super(mensagem);
    }

    public MensagemInvalidaException(String mensagem, Throwable causa) {
        super(mensagem, causa);
    }
}
