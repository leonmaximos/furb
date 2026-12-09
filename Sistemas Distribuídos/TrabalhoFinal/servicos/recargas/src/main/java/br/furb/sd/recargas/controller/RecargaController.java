package br.furb.sd.recargas.controller;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import br.furb.sd.recargas.dto.RecargaResponse;
import br.furb.sd.recargas.dto.SolicitarRecargaRequest;
import br.furb.sd.recargas.entity.Recarga;
import br.furb.sd.recargas.service.ComprovanteService;
import br.furb.sd.recargas.service.RecargaService;
import br.furb.sd.recargas.service.RecursoNaoEncontradoException;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/recargas")
public class RecargaController {

    private final RecargaService service;
    private final ComprovanteService comprovantes;

    public RecargaController(RecargaService service, ComprovanteService comprovantes) {
        this.service = service;
        this.comprovantes = comprovantes;
    }

    /**
     * API assíncrona (R3): responde 202 Accepted com o id da operação. 202 NÃO significa recarga
     * confirmada: o cliente acompanha o status em GET /api/recargas/{id}.
     */
    @PostMapping
    public ResponseEntity<Map<String, Object>> solicitar(@Valid @RequestBody SolicitarRecargaRequest req) {
        Recarga r = service.solicitar(req);
        URI status = URI.create("/api/recargas/" + r.getId());
        return ResponseEntity.accepted().location(status).body(Map.of(
                "id", r.getId(),
                "status", r.getStatus().name(),
                "acompanhar", status.toString()));
    }

    @GetMapping("/{id}")
    public RecargaResponse consultar(@PathVariable UUID id) {
        return service.consultar(id);
    }

    @GetMapping
    public List<RecargaResponse> listar(@RequestParam(defaultValue = "30") int limite) {
        return service.listarRecentes(Math.min(limite, 500));
    }

    @PostMapping("/{id}/iniciar")
    public RecargaResponse iniciar(@PathVariable UUID id) {
        service.iniciar(id);
        return service.consultar(id);
    }

    /** 202: a cobrança final e o comprovante são produzidos de forma assíncrona. */
    @PostMapping("/{id}/finalizar")
    public ResponseEntity<RecargaResponse> finalizar(@PathVariable UUID id) {
        service.finalizar(id);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.consultar(id));
    }

    @PostMapping("/{id}/cancelar")
    public RecargaResponse cancelar(@PathVariable UUID id) {
        service.cancelar(id);
        return service.consultar(id);
    }

    /** Lê o comprovante diretamente do S3. */
    @GetMapping(value = "/{id}/comprovante", produces = MediaType.APPLICATION_JSON_VALUE)
    public byte[] comprovante(@PathVariable UUID id) {
        Recarga r = service.buscar(id);
        if (r.getComprovanteChave() == null) {
            throw new RecursoNaoEncontradoException("Comprovante ainda não disponível para a recarga " + id);
        }
        return comprovantes.ler(r.getComprovanteChave());
    }
}
