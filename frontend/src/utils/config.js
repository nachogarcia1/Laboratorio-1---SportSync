// Configuración por entorno (Vite). Se define en frontend/.env o en las variables del hosting.
// VITE_API_URL: base del backend, sin barra final (por defecto, el backend local).
// VITE_WS_URL: endpoint WebSocket; si falta se deriva de VITE_API_URL (http→ws, https→wss).
export const API_URL = (import.meta.env.VITE_API_URL || "http://localhost:8080").replace(/\/+$/, "");

export const WS_URL = import.meta.env.VITE_WS_URL || `${API_URL.replace(/^http/, "ws")}/ws`;
