import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router-dom";
import NavbarPrivate from "../../components/navbar/NavbarPrivate";
import Footer from "../../components/footer/Footer";
import { apiFetch } from "../../utils/api";
import "./PagoResultado.css";

const INFO = {
  APROBADO:    { icon: "✓", color: "#16a34a", titulo: "¡Ya sos socio!",       texto: "Tu pago fue aprobado y tu membresía de 12 meses está activa." },
  PENDIENTE:   { icon: "⏳", color: "#d97706", titulo: "Pago pendiente",       texto: "Tu pago está siendo procesado. Cuando se acredite, tu membresía se activa sola." },
  RECHAZADO:   { icon: "✕", color: "#dc2626", titulo: "Pago rechazado",       texto: "El pago no se pudo completar. No se activó la membresía." },
  CANCELADO:   { icon: "✕", color: "#dc2626", titulo: "Pago cancelado",       texto: "Cancelaste el pago. No se activó la membresía." },
  VENCIDO:     { icon: "✕", color: "#dc2626", titulo: "Pago vencido",         texto: "El pago venció. No se activó la membresía." },
  REEMBOLSADO: { icon: "↩", color: "#6b7280", titulo: "Pago a reembolsar",    texto: "Ya eras socio, así que este pago se va a devolver." },
};

/** Vuelta del checkout de Mercado Pago tras pagar la cuota de socio. */
export default function PagoMembresia() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const pagoId = params.get("pago");
  const paymentId = params.get("payment_id") || params.get("collection_id");

  const [estado,  setEstado]  = useState(null);
  const [loading, setLoading] = useState(true);
  const [error,   setError]   = useState("");

  useEffect(() => {
    if (!pagoId) { setError("Falta el pago."); setLoading(false); return; }
    // El backend consulta el estado real a Mercado Pago (no confía en la URL)
    apiFetch(`/pagos/membresia/confirmar?pagoId=${pagoId}${paymentId ? `&paymentId=${paymentId}` : ""}`, { method: "POST" })
      .then(data => {
        setEstado(data?.estado);
        if (data?.token) {
          // El rol viaja en el JWT: se guarda el token nuevo y se actualiza el usuario de la sesión.
          const usuario = JSON.parse(sessionStorage.getItem("usuario") || "{}");
          sessionStorage.setItem("token", data.token);
          sessionStorage.setItem("usuario", JSON.stringify({
            ...usuario, rol: data.rol,
            fechaInicioSocio: data.fechaInicioSocio,
            fechaVencimientoSocio: data.fechaVencimientoSocio,
          }));
        }
      })
      .catch(e => setError(e.message))
      .finally(() => setLoading(false));
  }, [pagoId, paymentId]);

  const info = INFO[estado] || INFO.PENDIENTE;

  return (
    <div className="pago-page">
      <NavbarPrivate />
      <main className="pago-page__main">
        <div className="pago-card">
          {loading ? (
            <p className="pago-card__loading">Verificando el pago...</p>
          ) : error ? (
            <>
              <span className="pago-card__icon" style={{ color: "#dc2626" }}>✕</span>
              <h1 className="pago-card__titulo">No pudimos verificar el pago</h1>
              <p className="pago-card__texto">{error}</p>
            </>
          ) : (
            <>
              <span className="pago-card__icon" style={{ color: info.color }}>{info.icon}</span>
              <h1 className="pago-card__titulo" style={{ color: info.color }}>{info.titulo}</h1>
              <p className="pago-card__texto">{info.texto}</p>
            </>
          )}

          <div className="pago-card__actions">
            <button className="pago-card__btn pago-card__btn--primary" onClick={() => navigate("/perfil")}>
              Ver mi perfil
            </button>
            <button className="pago-card__btn" onClick={() => navigate("/home")}>
              Volver al inicio
            </button>
          </div>
        </div>
      </main>
      <Footer />
    </div>
  );
}
