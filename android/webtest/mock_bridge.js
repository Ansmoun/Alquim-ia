// Mock del puente Android (fiel a MainActivity.kt) para pruebas E2E del WebView.
// Se inyecta con add_init_script antes de que corra el módulo de index.html.
(function () {
  let estado = 'modelo_pendiente';
  let reqId = 0;
  const historial = [];

  const responder = (expr) => { try { eval(expr); } catch (e) { console.error('mock bridge', e, expr); } };

  window.Android = {
    engineStatus() { return estado; },
    cargarModelo() {
      setTimeout(() => { estado = 'listo'; responder("window.onEngineStatus && window.onEngineStatus('listo')"); }, 300);
    },
    listModels() {
      return JSON.stringify([
        { id: 'lfm25', nombre: 'LFM2.5-1.2B-Instruct-Q4_K_M', activo: true, roles: ['coordinador'], gguf: 'LFM2.5-1.2B-Instruct-Q4_K_M.gguf' },
        { id: 'qwen35', nombre: 'Qwen3.5-4B', activo: false, roles: ['cerebro'], gguf: 'sin .gguf' }
      ]);
    },
    activarModelo(id) {
      setTimeout(() => { estado = 'listo'; responder("window.onEngineStatus && window.onEngineStatus('listo')"); }, 200);
      return true;
    },
    quitarModelo(id) { return true; },
    asignarRol(id, rol) { return true; },
    chat(id, messagesJson, maxTokens, temperature) {
      historial.push(JSON.parse(messagesJson));
      setTimeout(() => {
        const msg = JSON.stringify({
          content: '[emoción: happy] ¡Hola! Soy tu asistente local respondiendo desde el motor simulado.'
        });
        responder('window.onChatResult && window.onChatResult(' + JSON.stringify(id) + ', ' + msg + ')');
      }, 250);
    },
    ruleTrigger(tipo, valor) { return '[]'; },
    leerReglas() { return JSON.stringify({ emocion: { feliz: '[]' } }); },
    escribirReglas(json) { return true; }
  };

  window.__mockBridge = { historial };
})();
