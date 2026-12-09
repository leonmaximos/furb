// Interface da demonstração. Todos os dados vêm das APIs reais (polling a cada 2 s).
const INTERVALO_MS = 2000;
let recargaSelecionada = null;
// Comprovante aberto ({id, json}). Fica guardado aqui porque o polling redesenha o detalhe a cada 2 s.
let comprovanteAberto = null;
let abaAtual = "operacao";
let estacoesCarregadas = false;

const $ = (sel) => document.querySelector(sel);

function esc(v) {
    return String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}
const curto = (id) => (id ? String(id).substring(0, 8) : "—");
const num = (v, casas = 2) => (v === null || v === undefined ? "—" : Number(v).toLocaleString("pt-BR", { minimumFractionDigits: casas, maximumFractionDigits: casas }));
const reais = (v) => (v === null || v === undefined ? "—" : "R$ " + num(v, 2));
const hora = (iso) => (iso ? new Date(iso).toLocaleTimeString("pt-BR") : "—");
const badge = (s) => `<span class="status s-${esc(s)}">${esc(s)}</span>`;

async function api(url, opcoes = {}) {
    const resp = await fetch(url, { headers: { "Content-Type": "application/json" }, ...opcoes });
    const texto = await resp.text();
    const corpo = texto ? JSON.parse(texto) : null;
    if (!resp.ok) {
        const erro = new Error((corpo && corpo.erro) || `HTTP ${resp.status}`);
        erro.status = resp.status;
        throw erro;
    }
    return { status: resp.status, corpo };
}

function conexao(ok, texto) {
    const el = $("#conexao");
    el.className = "conexao " + (ok ? "ok" : "falha");
    el.textContent = texto;
}

// ------------------------------------------------------------------ abas
function abrirAba(nome) {
    document.querySelectorAll(".aba").forEach((b) => b.classList.toggle("ativa", b.dataset.aba === nome));
    document.querySelectorAll(".painel").forEach((p) => p.classList.toggle("ativo", p.id === nome));
    abaAtual = nome;
    history.replaceState(null, "", "#" + nome);
}
document.querySelectorAll(".aba").forEach((botao) => botao.addEventListener("click", () => {
    abrirAba(botao.dataset.aba);
    atualizar();
}));
if (location.hash === "#monitoramento") abrirAba("monitoramento");

// ------------------------------------------------------------------ área operacional
function renderEstacoes(estacoes) {
    if (!Array.isArray(estacoes)) {
        $("#estacoes").innerHTML = `<p class="indisponivel">Serviço de Estações indisponível (${esc(estacoes && estacoes.erro)}). Dados não exibidos para não mostrar informação desatualizada.</p>`;
        return;
    }
    if (!estacoesCarregadas) {
        $("#sel-estacao").innerHTML = estacoes.map((e) => `<option value="${e.id}">${e.id} — ${esc(e.nome)}</option>`).join("");
        estacoesCarregadas = true;
    }
    $("#estacoes").innerHTML = estacoes.map((e) => {
        const uso = (Number(e.potenciaAlocadaKw) / Number(e.capacidadeKw)) * 100;
        return `<div class="estacao">
            <div class="estacao-topo"><strong>${e.id}. ${esc(e.nome)}</strong><span>${esc(e.cidade)}</span></div>
            <div class="barra ${uso >= 90 ? "cheia" : ""}"><div style="width:${uso.toFixed(1)}%"></div></div>
            <div class="legenda">Potência alocada <b>${num(e.potenciaAlocadaKw, 1)} kW</b> de ${num(e.capacidadeKw, 1)} kW —
                disponível <b>${num(e.potenciaDisponivelKw, 1)} kW</b></div>
            <div class="carregadores">${e.carregadores.map((c) => `
                <div class="carregador ${c.status}" title="${c.operacaoId ? "Operação " + esc(c.operacaoId) : ""}">
                    <b>${esc(c.codigo)}</b>${esc(c.tipoConector)} · ${num(c.potenciaMaximaKw, 0)} kW · ${reais(c.precoKwh)}/kWh<br>
                    ${esc(c.status)}${c.potenciaAlocadaKw ? " · " + num(c.potenciaAlocadaKw, 1) + " kW" : ""}
                </div>`).join("")}</div>
        </div>`;
    }).join("");
}

function acoes(r) {
    const b = [];
    if (r.status === "CONFIRMADA") {
        b.push(`<button class="acao" data-acao="iniciar" data-id="${r.id}">Iniciar</button>`);
        b.push(`<button class="acao perigo" data-acao="cancelar" data-id="${r.id}">Cancelar</button>`);
    }
    if (r.status === "EM_ANDAMENTO") b.push(`<button class="acao" data-acao="finalizar" data-id="${r.id}">Finalizar</button>`);
    if (r.comprovanteDisponivel) b.push(`<button class="acao secundaria" data-acao="comprovante" data-id="${r.id}">Comprovante</button>`);
    return b.join("");
}

function renderRecargas(lista) {
    $("#recargas").innerHTML = lista.length === 0 ? `<tr><td colspan="8" class="vazio">Nenhuma recarga ainda.</td></tr>` :
        lista.map((r) => `<tr class="${r.id === recargaSelecionada ? "selecionada" : ""}" data-sel="${r.id}">
            <td class="mono">${curto(r.id)}</td>
            <td>${r.estacaoId} · ${esc(r.tipoConector)}</td>
            <td>${badge(r.status)}</td>
            <td>${esc(r.codigoCarregador || "—")}</td>
            <td>${r.potenciaAlocadaKw ? num(r.potenciaAlocadaKw, 1) + " kW" : "—"}</td>
            <td>${r.energiaAtualKwh != null ? num(r.energiaAtualKwh, 3) : "—"} / ${num(r.energiaSolicitadaKwh, 1)} kWh</td>
            <td>${reais(r.valorTotal ?? r.valorAtual)}</td>
            <td>${acoes(r)}</td>
        </tr>`).join("");
}

async function renderDetalhe() {
    if (!recargaSelecionada) return;
    try {
        const { corpo: r } = await api(`/api/recargas/${recargaSelecionada}`);
        const progresso = r.energiaAtualKwh != null ? (Number(r.energiaAtualKwh) / Number(r.energiaSolicitadaKwh)) * 100 : 0;
        $("#detalhe").innerHTML = `
            <dl class="detalhe-grade">
                <dt>Operação</dt><dd class="mono">${esc(r.id)}</dd>
                <dt>Status</dt><dd>${badge(r.status)} ${r.motivo ? "— " + esc(r.motivo) : ""}</dd>
                <dt>Carregador</dt><dd>${esc(r.codigoCarregador || "—")} ${r.potenciaAlocadaKw ? "(" + num(r.potenciaAlocadaKw, 1) + " kW alocados)" : ""}</dd>
                <dt>Tarifa</dt><dd>${r.precoKwh ? reais(r.precoKwh) + "/kWh" : "—"}</dd>
                <dt>Pré-autorização</dt><dd>${reais(r.valorAutorizado)} ${r.autorizacaoId ? "(" + esc(r.autorizacaoId) + ")" : ""}</dd>
                <dt>Energia</dt><dd>${r.energiaAtualKwh != null ? num(r.energiaAtualKwh, 3) : "0"} de ${num(r.energiaSolicitadaKwh, 1)} kWh
                    <div class="barra"><div style="width:${progresso.toFixed(1)}%"></div></div></dd>
                <dt>Valor</dt><dd>${reais(r.valorTotal ?? r.valorAtual)}</dd>
                ${r.expiraEm ? `<dt>Expira em</dt><dd>${hora(r.expiraEm)}</dd>` : ""}
            </dl>
            <div>${acoes(r)}</div>
            <ul class="historico">${r.historico.map((h) => `<li class="${esc(h.tipo)}"><time>${hora(h.criadoEm)}</time><b>${esc(h.tipo)}</b> — ${esc(h.descricao)}</li>`).join("")}</ul>
            <div id="area-comprovante">${comprovanteAberto && comprovanteAberto.id === r.id
                ? `<h3>Comprovante (lido do S3) <button class="acao secundaria" data-fechar-comprovante="1">Fechar</button></h3><pre class="comprovante">${esc(comprovanteAberto.json)}</pre>`
                : ""}</div>`;
    } catch (e) {
        $("#detalhe").innerHTML = `<p class="indisponivel">Não foi possível consultar a recarga: ${esc(e.message)}</p>`;
    }
}

$("#form-recarga").addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const dados = Object.fromEntries(new FormData(ev.target).entries());
    dados.estacaoId = Number(dados.estacaoId);
    dados.potenciaMaximaVeiculoKw = Number(dados.potenciaMaximaVeiculoKw);
    dados.energiaSolicitadaKwh = Number(dados.energiaSolicitadaKwh);
    try {
        const { status, corpo } = await api("/api/recargas", { method: "POST", body: JSON.stringify(dados) });
        $("#resposta-solicitacao").textContent = `HTTP ${status} Accepted\n${JSON.stringify(corpo, null, 2)}`;
        recargaSelecionada = corpo.id;
        atualizar();
    } catch (e) {
        $("#resposta-solicitacao").textContent = "Erro: " + e.message;
    }
});

document.addEventListener("click", async (ev) => {
    const alvo = ev.target;
    if (alvo.dataset.fecharComprovante) {
        comprovanteAberto = null;
        await renderDetalhe();
        return;
    }
    if (alvo.dataset.acao) {
        ev.stopPropagation();
        const id = alvo.dataset.id;
        recargaSelecionada = id;
        try {
            if (alvo.dataset.acao === "comprovante") {
                const { corpo } = await api(`/api/recargas/${id}/comprovante`);
                comprovanteAberto = { id, json: JSON.stringify(corpo, null, 2) };
                await renderDetalhe();
                return;
            }
            await api(`/api/recargas/${id}/${alvo.dataset.acao}`, { method: "POST" });
        } catch (e) {
            alert(e.message);
        }
        atualizar();
        return;
    }
    const linha = alvo.closest("tr[data-sel]");
    if (linha) {
        recargaSelecionada = linha.dataset.sel;
        atualizar();
    }
});

// ------------------------------------------------------------------ área de monitoramento
function renderMonitoramento(m) {
    $("#coletado-em").textContent = "coletado às " + hora(m.coletadoEm);
    $("#servicos").innerHTML = Object.entries(m.servicos).map(([nome, s]) =>
        `<span class="chip ${s.disponivel ? "on" : "off"}">${s.disponivel ? "●" : "✖"} ${esc(nome)}</span>`).join("");

    const r = m.recargas;
    const st = r.porStatus || {};
    const pendentes = (st.AGUARDANDO_RESERVA || 0) + (st.AGUARDANDO_PAGAMENTO || 0);
    const contador = (rotulo, valor, classe = "") => `<div class="contador ${classe}"><div class="valor">${valor}</div><div class="rotulo">${rotulo}</div></div>`;
    $("#contadores").innerHTML = [
        contador("Recebidas (total)", r.total),
        contador("Pendentes (em processamento)", pendentes, pendentes ? "alerta" : ""),
        contador("Confirmadas / em andamento", (st.CONFIRMADA || 0) + (st.EM_ANDAMENTO || 0) + (st.FINALIZADA || 0)),
        contador("Concluídas", st.CONCLUIDA || 0),
        contador("Recusadas (sem recurso)", st.RECUSADA || 0),
        contador("Canceladas", st.CANCELADA || 0, st.CANCELADA ? "erro" : ""),
        contador("Expiradas", st.EXPIRADA || 0, st.EXPIRADA ? "erro" : ""),
        contador("Compensações enviadas / confirmadas", `${r.compensacoesEnviadas} / ${r.compensacoesConfirmadas}`),
        contador("Respostas tardias tratadas", r.respostasTardias, r.respostasTardias ? "alerta" : ""),
        contador("Mensagens processadas (Recargas)", r.mensagensProcessadas),
    ].join("");

    $("#filas").innerHTML = m.filas.map((f) => {
        const dlq = f.nome.endsWith("-dlq");
        if (!f.disponivel) return `<tr><td>${esc(f.nome)}</td><td colspan="2" class="indisponivel">indisponível (${esc(f.erro)})</td></tr>`;
        return `<tr class="${dlq ? "dlq" : ""} ${dlq && f.visiveis === 0 ? "vazia" : ""}"><td>${esc(f.nome)}</td><td>${f.visiveis}</td><td>${f.emProcessamento}</td></tr>`;
    }).join("");

    const e = m.estacoes || {};
    const p = m.pagamentos || {};
    const linhaOutbox = (nome, valor) => `<tr><td>${nome}</td><td>${valor === undefined ? '<span class="indisponivel">indisponível</span>' : valor}</td></tr>`;
    const instancias = e.mensagensPorInstancia ? Object.entries(e.mensagensPorInstancia).map(([i, n]) => `<tr><td class="mono">${esc(i)}</td><td>${n}</td></tr>`).join("") : "";
    $("#outbox").innerHTML = `
        <table class="tabela compacta"><thead><tr><th>Outbox pendente</th><th>Mensagens</th></tr></thead><tbody>
            ${linhaOutbox("Recargas", r.outboxPendentes)}
            ${linhaOutbox("Estações", e.outboxPendentes)}
            ${linhaOutbox("Pagamentos", p.outboxPendentes)}
        </tbody></table>
        <h3 style="font-size:14px;margin:10px 0 4px">Mensagens processadas por réplica de Estações</h3>
        <table class="tabela compacta"><tbody>${instancias || '<tr><td class="indisponivel">indisponível</td></tr>'}</tbody></table>`;

    if (e.invariantes) {
        $("#invariantes").innerHTML = `
            <p>Invariantes no banco: ${e.invariantesOk ? '<span class="ok-badge">✔ OK</span>' : '<span class="falha-badge">✖ VIOLADAS</span>'}
               <small>(potência alocada = soma das reservas ativas ≤ capacidade; 1 reserva ativa por carregador)</small></p>
            <table class="tabela compacta"><thead><tr><th>Estação</th><th>Capacidade</th><th>Alocada</th><th>Soma reservas ativas</th><th>Reservas ativas</th><th>Carregadores ocupados</th></tr></thead>
            <tbody>${e.invariantes.map((i) => `<tr><td>${i.estacao_id}</td><td>${num(i.capacidade_kw, 1)} kW</td><td>${num(i.potencia_alocada_kw, 1)} kW</td><td>${num(i.soma_reservas_ativas, 1)} kW</td><td>${i.reservas_ativas}</td><td>${i.carregadores_ocupados}</td></tr>`).join("")}</tbody></table>
            <p class="legenda">Reservas por status: ${esc(JSON.stringify(e.reservasPorStatus || {}))}</p>`;
    } else {
        $("#invariantes").innerHTML = `<p class="indisponivel">Serviço de Estações indisponível.</p>`;
    }

    if (p.pagamentosPorStatus) {
        $("#pagamentos").innerHTML = `
            <table class="tabela compacta"><tbody>
                ${Object.entries(p.pagamentosPorStatus).map(([s, n]) => `<tr><td>${esc(s)}</td><td>${n}</td></tr>`).join("") || '<tr><td class="vazio">nenhum pagamento</td></tr>'}
                <tr><td>Valor pré-autorizado em aberto</td><td>${reais(p.valorAutorizadoEmAberto)}</td></tr>
                <tr><td>Valor capturado (cobrado)</td><td>${reais(p.valorCapturadoTotal)}</td></tr>
                <tr><td>Mensagens processadas (Pagamentos)</td><td>${p.mensagensProcessadas}</td></tr>
            </tbody></table>`;
    } else {
        $("#pagamentos").innerHTML = `<p class="indisponivel">Serviço de Pagamentos indisponível.</p>`;
    }

    $("#eventos").innerHTML = m.eventosRecentes.map((ev) => `<tr>
        <td>${hora(ev.criadoEm)}</td><td class="mono">${esc(ev.recargaId)}</td><td>${esc(ev.tipo)}</td><td>${badge(ev.status)}</td><td>${esc(ev.descricao)}</td></tr>`).join("");
}

// ------------------------------------------------------------------ ciclo de atualização
async function atualizar() {
    try {
        if (abaAtual === "operacao") {
            const [estacoes, recargas] = await Promise.all([api("/api/painel/estacoes"), api("/api/recargas?limite=15")]);
            renderEstacoes(estacoes.corpo);
            renderRecargas(recargas.corpo);
            await renderDetalhe();
        } else {
            const { corpo } = await api("/api/painel/monitoramento");
            $("#aviso-monitor").classList.add("oculto");
            $("#monitoramento").classList.remove("desatualizado");
            renderMonitoramento(corpo);
        }
        conexao(true, "online · " + new Date().toLocaleTimeString("pt-BR"));
    } catch (e) {
        conexao(false, "Recargas indisponível");
        // Não exibe dados antigos como se fossem atuais.
        $("#aviso-monitor").textContent = "Serviço Recargas indisponível — os dados abaixo estão DESATUALIZADOS (" + e.message + ")";
        $("#aviso-monitor").classList.remove("oculto");
        $("#monitoramento").classList.add("desatualizado");
        $("#operacao").classList.add("desatualizado");
        return;
    }
    $("#operacao").classList.remove("desatualizado");
}

atualizar();
setInterval(atualizar, INTERVALO_MS);
