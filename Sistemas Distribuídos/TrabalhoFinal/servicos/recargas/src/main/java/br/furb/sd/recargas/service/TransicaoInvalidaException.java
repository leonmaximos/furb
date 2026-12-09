package br.furb.sd.recargas.service;

public class TransicaoInvalidaException extends RuntimeException {
    public TransicaoInvalidaException(String mensagem) {
        super(mensagem);
    }
}
