import { useState, useEffect } from "react";
import { useNavigate } from "react-router-dom";
import NavbarPrivate from "../../components/navbar/NavbarPrivate";
import Footer from "../../components/footer/Footer";
import { apiFetch } from "../../utils/api";
import "./MisReservas.css";

const MESES = ["Enero","Febrero","Marzo","Abril","Mayo","Junio","Julio","Agosto","Septiembre","Octubre","Noviembre","Diciembre"];

function formatFecha(fechaStr) {
  if (!fechaStr) return "";
  const [y, m, d] = fechaStr.split("-");
  return `${parseInt(d)} de ${MESES[parseInt(m) - 1]}, ${y}`;
}

function formatHora(horaStr) {
  if (!horaStr) return "";
  return horaStr.substring(0, 5);
}

function isPast(fechaStr) {
  const hoy = new Date();
  hoy.setHours(0, 0, 0, 0);
  const reservaFecha = new Date(fechaStr + "T00:00:00");
  return reservaFecha < hoy;
}

function MisReservas() {
  const navigate = useNavigate();

  const [reservas,             setReservas]             = useState([]);
  const [loading,              setLoading]              = useState(true);
  const [error,                setError]                = useState("");
  const [cancelando,           setCancelando]           = useState(null);
  const [cancelError,          setCancelError]          = useState("");
  const [detalleModal,         setDetalleModal]         = useState(null);
  const [mostrarHistorial,     setMostrarHistorial]     = useState(false);
  const [reservasCalificadas,  setReservasCalificadas]  = useState(new Set());
  const [modalCancelarReserva, setModalCancelarReserva] = useState(null);

  const usuario = (() => {
    try { return JSON.parse(sessionStorage.getItem("usuario")); }
    catch { return null; }
  })();

  useEffect(() => {
    if (!usuario?.id) return;
    apiFetch(`/reservas/usuario/${usuario.id}`)
      .then(async data => {
        setReservas(data);
        // Las reservas que siguen esperando un pago se concilian con Mercado Pago: si el pago ya se aprobó pero
        // el aviso no llegó (webhook o vuelta al sitio), se confirman ahora.
        const pendientes = data.filter(r => r.estado === "PENDIENTE_PAGO");
        if (pendientes.length > 0) {
          await Promise.allSettled(
            pendientes.map(r => apiFetch(`/pagos/confirmar?reservaId=${r.id}`, { method: "POST" }))
          );
          setReservas(await apiFetch(`/reservas/usuario/${usuario.id}`));
        }
        return apiFetch(`/criticas/canchas/usuario/${usuario.id}`);
      })
      .then(criticas => {
        setReservasCalificadas(new Set(criticas.map(c => c.reservaId)));
      })
      .catch(err => setError(err.message))
      .finally(() => setLoading(false));
  }, []);

  const proximas    = reservas.filter(r => r.estado === "ACTIVA" && !isPast(r.fecha));
  const historial   = reservas.filter(r => r.estado !== "ACTIVA" || isPast(r.fecha));
  const completadas = historial.filter(r => isPast(r.fecha)).length;

  async function handleCancelar(reservaId) {
    setCancelando(reservaId);
    setCancelError("");
    setModalCancelarReserva(null);
    try {
      await apiFetch(`/reservas/${reservaId}/cancelar`, {
        method: "PUT",
        body: JSON.stringify({ usuarioId: usuario.id })
      });
      // Cancelar una reserva de un evento cancela todo el evento.
      const grupo = reservas.find(r => r.id === reservaId)?.grupoEvento;
      setReservas(prev =>
        prev.map(r => (r.id === reservaId || (grupo && r.grupoEvento === grupo)) ? { ...r, estado: "CANCELADA" } : r)
      );
    } catch (e) {
      setCancelError(e.message);
      setTimeout(() => setCancelError(""), 4000);
    } finally {
      setCancelando(null);
    }
  }

  function getStatus(r) {
    if (r.estado === "CANCELADA") return { text: "Cancelada",  color: "#ea2f2f" };
    if (r.estado === "PENDIENTE_PAGO") return { text: "Pendiente de pago", color: "#d97706" };
    if (isPast(r.fecha))          return { text: "Completada", color: "#6c757d" };
    return                               { text: "Confirmada", color: "#28a745" };
  }

  function getNombreCancha(r) {
    return r.cancha ? `Cancha de Fútbol ${r.cancha.tipo}` : "Cancha";
  }

  /** Texto corto de los extras de una reserva, por ejemplo "Pelota ×2, Pecheras ×1". */
  function resumenExtras(r) {
    return (r.equipamiento || [])
      .map(e => `${e.item?.nombre ?? "Extra"} ×${e.cantidad}`)
      .join(", ");
  }

  function getNombreSede(r) {
    return r.cancha?.sede ? `Sede ${r.cancha.sede.nombre}` : "";
  }

  const listaVisible = mostrarHistorial ? [...proximas, ...historial] : proximas;

  return (
    <div className="mis-reservas-page">
      <NavbarPrivate />
      <main className="mis-reservas__main">
        <h1 className="mis-reservas__title">¡Hacé tu Reserva!</h1>

        {usuario?.acreditado && (
          <div className="banner-socio">
            <span>ℹ ¡Eres socio! Disfruta de descuentos exclusivos en tus reservas.</span>
            <button className="banner-socio__btn">Ver Beneficios</button>
          </div>
        )}

        {cancelError && <p className="mis-reservas__error">{cancelError}</p>}

        <div className="mis-reservas__grid">

          {/* Lista */}
          <div className="mis-reservas__lista">
            <h2 className="lista-titulo">
              {mostrarHistorial ? "Todas las Reservas" : "Próximas Reservas"}
            </h2>

            {loading && <p className="mis-reservas__estado">Cargando...</p>}
            {error   && <p className="mis-reservas__estado mis-reservas__estado--error">{error}</p>}

            {!loading && listaVisible.length === 0 && (
              <p className="mis-reservas__estado">No tenés reservas próximas.</p>
            )}

            {listaVisible.map(reserva => {
              const status = getStatus(reserva);
              const pasada = isPast(reserva.fecha);
              return (
                <div key={reserva.id} className={`reserva-card ${pasada ? "reserva-card--pasada" : ""}`}>
                  <div className="reserva-card__img"></div>
                  <div className="reserva-card__info">
                    <h3 className="reserva-card__nombre">
                      {reserva.grupoEvento && <span title="Reserva de un evento de socios">🎉 </span>}
                      {getNombreCancha(reserva)} - {getNombreSede(reserva)}
                    </h3>
                    <p className="reserva-card__fecha">📅 {formatFecha(reserva.fecha)}</p>
                    <p className="reserva-card__hora">⏰ {formatHora(reserva.horaInicio)} - {formatHora(reserva.horaFin)} hs</p>
                    {reserva.equipamiento?.length > 0 && (
                      <p className="reserva-card__hora">🎒 Extras: {resumenExtras(reserva)}</p>
                    )}
                    <span className="reserva-card__status" style={{ color: status.color }}>
                      {status.text}
                    </span>
                  </div>
                  <div className="reserva-card__acciones">
                    <button
                      className="reserva-btn reserva-btn--detalle"
                      onClick={() => setDetalleModal(reserva)}
                    >
                      Ver Detalles
                    </button>
                    {reserva.estado === "ACTIVA" && !pasada && (
                      <button
                        className="reserva-btn reserva-btn--cancelar"
                        onClick={() => setModalCancelarReserva(reserva.id)}
                        disabled={cancelando === reserva.id}
                      >
                        {cancelando === reserva.id ? "Cancelando..." : "Cancelar"}
                      </button>
                    )}
                    {pasada && reserva.estado === "ACTIVA" && (
                      reservasCalificadas.has(reserva.id) ? (
                        <button className="reserva-btn" disabled style={{ opacity: 0.6 }}>✓ Calificado</button>
                      ) : (
                        <button
                          className="reserva-btn reserva-btn--detalle"
                          onClick={() => navigate("/calificar", { state: { reserva } })}
                        >
                          ★ Calificar
                        </button>
                      )
                    )}
                  </div>
                </div>
              );
            })}
          </div>

          {/* Aside */}
          <aside className="mis-reservas__aside">
            <div className="aside-card">
              <h3 className="aside-title">Acciones Rápidas</h3>
              <button className="accion-btn accion-btn--primary" onClick={() => navigate("/sedes")}>
                + Nueva Reserva
              </button>
              <button
                className="accion-btn accion-btn--secondary"
                onClick={() => setMostrarHistorial(h => !h)}
              >
                📋 {mostrarHistorial ? "Próximas Reservas" : "Historial de Reservas"}
              </button>
              <button
                className="accion-btn accion-btn--secondary"
                onClick={() => navigate("/mis-calificaciones")}
              >
                ★ Mis Calificaciones
              </button>
            </div>

            <div className="aside-card">
              <h3 className="aside-title">Resumen de Actividad</h3>
              <div className="actividad-row">
                <span>Reservas Activas:</span>
                <span className="actividad-valor">{proximas.length}</span>
              </div>
              <div className="actividad-row">
                <span>Reservas Completadas:</span>
                <span className="actividad-valor">{completadas}</span>
              </div>
              <div className="actividad-row">
                <span>Puntos de Fidelidad:</span>
                <span className="actividad-valor">{completadas * 10} 🏆</span>
              </div>
            </div>
          </aside>

        </div>
      </main>

      {/* Detalle Modal */}
      {detalleModal && (
        <div className="modal-overlay" onClick={() => setDetalleModal(null)}>
          <div className="modal-box" onClick={e => e.stopPropagation()}>
            <h2 className="modal-title">Detalle de Reserva</h2>
            <div className="modal-info">
              <p><strong>Cancha:</strong> {getNombreCancha(detalleModal)}</p>
              <p><strong>Sede:</strong> {getNombreSede(detalleModal)}</p>
              <p><strong>Fecha:</strong> {formatFecha(detalleModal.fecha)}</p>
              <p><strong>Horario:</strong> {formatHora(detalleModal.horaInicio)} - {formatHora(detalleModal.horaFin)} hs</p>
              <p><strong>Estado:</strong> {getStatus(detalleModal).text}</p>
              <p><strong>Iluminación:</strong> {detalleModal.iluminacion ? "Sí" : "No"}</p>
              <div>
                <p><strong>Extras:</strong> {detalleModal.equipamiento?.length ? "" : "Ninguno"}</p>
                {detalleModal.equipamiento?.length > 0 && (
                  <ul style={{ margin: "4px 0 8px 18px", padding: 0 }}>
                    {detalleModal.equipamiento.map(e => (
                      <li key={e.id}>
                        {e.item?.nombre ?? "Extra"} ×{e.cantidad} — ${(e.cantidad * e.precioUnitario).toLocaleString("es-AR")}
                      </li>
                    ))}
                  </ul>
                )}
              </div>
              <p><strong>Precio total:</strong> ${detalleModal.precioTotal?.toLocaleString("es-AR")}</p>
            </div>
            <div className="modal-actions">
              {isPast(detalleModal.fecha) && detalleModal.estado === "ACTIVA" && (
                <button
                  className="modal-btn modal-btn--confirm"
                  onClick={() => {
                    setDetalleModal(null);
                    navigate("/calificar", { state: { reserva: detalleModal } });
                  }}
                >
                  Calificar Experiencia
                </button>
              )}
              <button className="modal-btn modal-btn--cancel" onClick={() => setDetalleModal(null)}>
                Cerrar
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Modal Confirmar Cancelar Reserva */}
      {modalCancelarReserva && (
        <div className="modal-overlay" onClick={() => setModalCancelarReserva(null)}>
          <div className="modal-box" onClick={e => e.stopPropagation()}>
            <h2 className="modal-title">Cancelar Reserva</h2>
            <div className="modal-info">
              {(() => {
                const r = reservas.find(x => x.id === modalCancelarReserva);
                const del = r?.grupoEvento ? reservas.filter(x => x.grupoEvento === r.grupoEvento && x.estado === "ACTIVA") : [];
                return del.length > 1
                  ? <p>Esta reserva es parte de un evento: se cancelarán <strong>las {del.length} canchas del evento</strong>. ¿Seguro que querés continuar?</p>
                  : <p>¿Estás seguro que querés cancelar esta reserva?</p>;
              })()}
            </div>
            <div className="modal-actions">
              <button className="modal-btn modal-btn--cancel" onClick={() => setModalCancelarReserva(null)}>
                Volver
              </button>
              <button
                className="modal-btn modal-btn--confirm"
                style={{ background: "#ef4444" }}
                onClick={() => handleCancelar(modalCancelarReserva)}
              >
                Sí, cancelar
              </button>
            </div>
          </div>
        </div>
      )}

      <Footer />
    </div>
  );
}

export default MisReservas;