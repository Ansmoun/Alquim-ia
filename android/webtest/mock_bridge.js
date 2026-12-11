// Mock del puente Android (fiel a MainActivity.kt) para pruebas E2E del WebView.
// Se inyecta con add_init_script antes de que corra el módulo de index.html.
// El chat NO pasa por el puente: la UI habla por HTTP con un llama-server
// simulado (ServidorChat en webtest.py) cuyo puerto llega en window.__mockPuerto.
(function () {
  let estado = 'modelo_pendiente';
  const llamadas = { ttsHablar: [], ttsConfigurar: [], ttsFin: 0, sttIniciar: 0, sttParar: 0,
    activar: [], quitar: [], guardarFondo: [], quitarFondo: 0,
    guardarConfig: [], cargarModelo: 0 };
  const responder = (expr) => { try { eval(expr); } catch (e) { console.error('mock bridge', e, expr); } };

  window.Android = {
    version() { return '5.0.0-mock'; },
    engineStatus() { return estado; },
    diagnostico() {
      return JSON.stringify({
        puente: '5.0.0-mock',
        estado: estado,
        modelo: estado === 'sin_modelo' ? null : 'LFM2.5-1.2B-Instruct-Q4_K_M.gguf',
        contexto: 4096,
        servidor_vivo: estado === 'listo',
        puerto: window.__mockPuerto || 8741,
        ultimas_metricsas: { tokens: 18, ms: 1500, tps: '12.0' },
        logs: ['[00:00:00] app iniciada (puente 5.0.0-mock)', '[00:00:01] servidor listo en 1.2s']
      });
    },
    cargarModelo() {
      llamadas.cargarModelo++;
      setTimeout(() => { estado = 'listo'; responder("window.onEngineStatus && window.onEngineStatus('listo')"); }, 300);
    },
    getConfig() {
      return JSON.stringify({
        systemPrompt: 'Eres Aria, una IA local de pruebas.',
        maxTokens: 512, temperature: 0.7, puerto: window.__mockPuerto || 8741,
      });
    },
    guardarConfig(json) {
      llamadas.guardarConfig.push(json);
      return true;
    },
    listModels() {
      return JSON.stringify([
        { id: 'lfm25', nombre: 'LFM2.5-1.2B-Instruct-Q4_K_M', activo: true, roles: ['coordinador'], gguf: 'LFM2.5-1.2B-Instruct-Q4_K_M.gguf' },
        { id: 'qwen35', nombre: 'Qwen3.5-4B', activo: false, roles: [], gguf: 'sin .gguf' }
      ]);
    },
    activarModelo(id) {
      llamadas.activar.push(id);
      setTimeout(() => { estado = 'listo'; responder("window.onEngineStatus && window.onEngineStatus('listo')"); }, 200);
      return true;
    },
    quitarModelo(id) { llamadas.quitar.push(id); return true; },
    asignarRol(id, rol) { return true; },
    quitarRol(id, rol) { return true; },
    guardarFondo(dataUrl) {
      llamadas.guardarFondo.push(String(dataUrl).length);
      return '/fondo-usuario.jpg';
    },
    quitarFondo() { llamadas.quitarFondo++; },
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

  window.__mockBridge = { llamadas };

  [150, 500, 1000].forEach((t) =>
    setTimeout(() => responder('window.onTtsListo && window.onTtsListo(true)'), t));
})();
