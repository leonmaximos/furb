package br.furb.sd.recargas.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import br.furb.sd.recargas.entity.Recarga;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

/** Comprovantes de recarga armazenados no Amazon S3 (emulado). */
@Service
public class ComprovanteService {

    private final S3Client s3;
    private final ObjectMapper mapper;
    private final String bucket;

    public ComprovanteService(S3Client s3, ObjectMapper mapper, @Value("${app.bucket-comprovantes}") String bucket) {
        this.s3 = s3;
        this.mapper = mapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
        this.bucket = bucket;
    }

    /** Grava o comprovante. A chave é derivada do id da recarga, então regravar é idempotente. */
    public String gerar(Recarga r, BigDecimal valorCobrado) {
        String chave = "comprovantes/" + r.getId() + ".json";
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("comprovante", "Recarga de veículo elétrico");
        dados.put("recargaId", r.getId());
        dados.put("clienteId", r.getClienteId());
        dados.put("estacaoId", r.getEstacaoId());
        dados.put("carregador", r.getCodigoCarregador());
        dados.put("tipoConector", r.getTipoConector());
        dados.put("potenciaAlocadaKw", r.getPotenciaAlocadaKw());
        dados.put("inicio", r.getInicioEm());
        dados.put("fim", r.getFimEm());
        dados.put("energiaEntregueKwh", r.getEnergiaEntregueKwh());
        dados.put("tarifaReaisPorKwh", r.getPrecoKwh());
        dados.put("valorCobrado", valorCobrado);
        dados.put("autorizacaoPagamento", r.getAutorizacaoId());
        dados.put("emitidoEm", Instant.now());
        try {
            s3.putObject(b -> b.bucket(bucket).key(chave).contentType("application/json"),
                    RequestBody.fromBytes(mapper.writeValueAsBytes(dados)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao gerar comprovante", e);
        }
        return chave;
    }

    public byte[] ler(String chave) {
        return s3.getObjectAsBytes(b -> b.bucket(bucket).key(chave)).asByteArray();
    }
}
