// Mock del puente Android (fiel a MainActivity.kt) para pruebas E2E del WebView.
// Se inyecta con add_init_script antes de que corra el módulo de index.html.
// Configurable con window.__mockConfig = { modoChat: 'ok'|'error'|'mudo', cancelable: bool }
(function () {
  const cfg = Object.assign({ modoChat: 'ok', cancelable: true }, window.__mockConfig || {});
  let estado = 'modelo_pendiente';
  let reqId = 0;
  let cancelado = false;
  const historial = [];
  const llamadas = { ttsHablar: [], ttsConfigurar: [], ttsFin: 0, sttIniciar: 0, sttParar: 0,
    activar: [], quitar: [], cancelarChat: 0, tokens: [],
    guardarFondo: [], quitarFondo: 0 };
  let fondoGuardado = null;

  const responder = (expr) => { try { eval(expr); } catch (e) { console.error('mock bridge', e, expr); } };

  window.Android = {
    version() { return '4.0.0-mock'; },
    engineStatus() { return estado; },
    diagnostico() {
      return JSON.stringify({
        puente: '4.0.0-mock',
        estado: estado,
        modelo: estado === 'sin_modelo' ? null : 'LFM2.5-1.2B-Instruct-Q4_K_M.gguf',
        contexto: 4096,
        ultimas_metricsas: { tokens: 18, ms: 1500, tps: '12.0' },
        logs: ['[00:00:00] app iniciada (puente 4.0.0-mock)', '[00:00:01] modelo listo en 1.2s']
      });
    },
    cargarModelo() {
      setTimeout(() => { estado = 'listo'; responder("window.onEngineStatus && window.onEngineStatus('listo')"); }, 300);
    },
    listModels() {
      return JSON.stringify([
        { id: 'lfm25', nombre: 'LFM2.5-1.2B-Instruct-Q4_K_M', activo: true, roles: ['coordinador'], gguf: 'LFM2.5-1.2B-Instruct-Q4_K_M.gguf' },
        { id: 'qwen35', nombre: 'Qwen3.5-4B', activo: false, roles: ['cerebro'], gguf: 'sin .gguf' }
      ]);
    },
    quitarRol(id, rol) { return true; },
    activarModelo(id) {
      llamadas.activar.push(id);
      setTimeout(() => { estado = 'listo'; responder("window.onEngineStatus && window.onEngineStatus('listo')"); }, 200);
      return true;
    },
    quitarModelo(id) { llamadas.quitar.push(id); return true; },
    asignarRol(id, rol) { return true; },
    guardarFondo(dataUrl) {
      llamadas.guardarFondo.push(String(dataUrl).length);
      fondoGuardado = '/fondo-usuario.jpg';
      return fondoGuardado;
    },
    quitarFondo() { llamadas.quitarFondo++; fondoGuardado = null; },
    cancelarChat() {
      llamadas.cancelarChat++;
      if (cfg.cancelable) {
        cancelado = true;
        const id = 'r' + reqId;
        setTimeout(() => responder('window.onChatResult && window.onChatResult(' + JSON.stringify(id) +
          ', ' + JSON.stringify({ error: 'cancelado' }) + ')'), 60);
      }
    },
    chatRol(id, messagesJson, maxTokens, temperature, rol) {
      llamadas.rol = llamadas.rol || [];
      llamadas.rol.push(rol || 'auto');
      return window.Android.chat(id, messagesJson, maxTokens, temperature);
    },
    chat(id, messagesJson, maxTokens, temperature) {
      historial.push(JSON.parse(messagesJson));
      reqId++;
      if (cfg.modoChat === 'error') {
        setTimeout(() => responder('window.onChatResult && window.onChatResult(' + JSON.stringify(id) +
          ', ' + JSON.stringify({ error: 'motor no listo (sin_modelo)' }) + ')'), 200);
        return;
      }
      if (cfg.modoChat === 'mudo') return;
      const piezas = ['[emoción: happy] ', '¡Hola! ', 'Soy tu asistente ', 'local respondiendo ', 'desde el motor simulado.'];
      piezas.forEach((pieza, i) => {
        setTimeout(() => {
          llamadas.tokens.push(pieza);
          responder('window.onChatToken && window.onChatToken(' +
            JSON.stringify({ id: id, pieza: pieza }) + ')');
        }, 80 + i * 90);
      });
      setTimeout(() => {
        if (cancelado) return;
        const msg = JSON.stringify({
          content: '[emoción: happy] ¡Hola! Soy tu asistente local respondiendo desde el motor simulado.',
          tokens: 18, ms: 1500, primer_ms: 380, prompt_n: 42, cache_n: 17,
          plantilla: 'gguf', modelo: 'LFM2.5-1.2B-Instruct-Q4_K_M'
        });
        responder('window.onChatResult && window.onChatResult(' + JSON.stringify(id) + ', ' + msg + ')');
      }, 250 + piezas.length * 90);
    },
    ruleTrigger(tipo, valor) { return '[]'; },
    leerReglas() { return JSON.stringify({ emocion: { feliz: '[]' } }); },
    escribirReglas(json) { return true; },

    ttsListar() {
      return JSON.stringify([
        { nombre: 'es-es-x-loc-local', idioma: 'es-ES', red: false },
        { nombre: 'es-us-x-apa-network', idioma: 'es-US', red: true }
      ]);
    },
    ttsConfigurar(voz, velocidad, tono) {
      llamadas.ttsConfigurar.push([voz, velocidad, tono]);
      return true;
    },
    ttsHablar(texto) {
      llamadas.ttsHablar.push(texto);
      responder('window.onTtsInicio && window.onTtsInicio()');
      const palabras = texto.split(/\s+/);
      let pos = 0;
      palabras.forEach((p, i) => {
        const inicio = pos, fin = pos + p.length;
        pos += p.length + 1;
        setTimeout(() => responder('window.onTtsRango && window.onTtsRango(' + inicio + ',' + fin + ')'), 60 + i * 70);
      });
      setTimeout(() => { llamadas.ttsFin++; responder('window.onTtsFin && window.onTtsFin()'); }, 60 + palabras.length * 70 + 200);
    },
    ttsParar() { llamadas.ttsParar = (llamadas.ttsParar || 0) + 1; },

    sttDisponible() { return true; },
    sttIniciar() {
      llamadas.sttIniciar++;
      responder('window.onEscuchaListo && window.onEscuchaListo()');
      setTimeout(() => responder('window.onEscuchaRms && window.onEscuchaRms(12.5)'), 80);
      setTimeout(() => responder("window.onEscuchaParcial && window.onEscuchaParcial('hola')"), 200);
      setTimeout(() => responder("window.onEscuchaFinal && window.onEscuchaFinal('hola, ¿quién eres?')"), 400);
    },
    sttParar() { llamadas.sttParar++; }
  };

  window.__mockBridge = { historial, llamadas };

  [150, 500, 1000].forEach((t) =>
    setTimeout(() => responder('window.onTtsListo && window.onTtsListo(true)'), t));
})();
