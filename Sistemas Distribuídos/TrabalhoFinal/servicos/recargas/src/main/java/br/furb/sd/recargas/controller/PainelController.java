package br.furb.sd.recargas.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import br.furb.sd.recargas.service.MonitoramentoService;

/** Endpoints de leitura usados pela interface web (área operacional e de monitoramento). */
@RestController
@RequestMapping("/api/painel")
public class PainelController {

    private final MonitoramentoService monitoramento;

    public PainelController(MonitoramentoService monitoramento) {
        this.monitoramento = monitoramento;
    }

    @GetMapping("/estacoes")
    public Object estacoes() {
        return monitoramento.estacoes();
    }

    @GetMapping("/monitoramento")
    public Map<String, Object> monitoramento() {
        return monitoramento.coletar();
    }
}
