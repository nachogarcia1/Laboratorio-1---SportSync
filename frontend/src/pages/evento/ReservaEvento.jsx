import { useState, useEffect, useMemo } from "react";
import { useParams, useNavigate } from "react-router-dom";
import NavbarPrivate from "../../components/navbar/NavbarPrivate";
import Footer from "../../components/footer/Footer";
import { apiFetch } from "../../utils/api";
import "./ReservaEvento.css";

const DIAS_MAX_SOCIO = 30;

function toFechaISO(offsetDias) {
  const d = new Date();
  d.setDate(d.getDate() + offsetDias);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

const hh = (h) => `${String(h).padStart(2, "0")}:00`;
const pesos = (n) => `$${Math.round(n).toLocaleString("es-AR")}`;

/** Un socio reserva varias canchas de una sede, el mismo día y horario (evento). Todo o nada, un solo pago. */
function ReservaEvento() {
  const { id } = useParams();
  const navigate = useNavigate();
  const usuario = (() => {
    try { return JSON.parse(sessionStorage.getItem("usuario")); } catch { return null; }
  })();

  const [sede, setSede] = useState(null);
  const [fecha, setFecha] = useState(toFechaISO(1));
  const [inicio, setInicio] = useState(18);
  const [fin, setFin] = useState(19);
  const [iluminacion, setIluminacion] = useState(false);
  const [canchas, setCanchas] = useState(null);     // null = todavía no se buscó
  const [elegidas, setElegidas] = useState(new Set());
  const [metodo, setMetodo] = useState("TARJETA_CREDITO");
  const [buscando, setBuscando] = useState(false);
  const [pagando, setPagando] = useState(false);
  const [error, setError] = useState("");
  const [ocupadas, setOcupadas] = useState([]);

  useEffect(() => {
    apiFetch(`/sedes/${id}`).then(setSede).catch(() => setError("No se pudo cargar la sede."));
  }, [id]);

  // Horas que ofrece la sede (de su apertura a su cierre).
  const horas = useMemo(() => {
    const abre = parseInt((sede?.horaApertura || "08:00").slice(0, 2), 10);
    const cierra = parseInt((sede?.horaCierre || "22:00").slice(0, 2), 10);
    const lista = [];
    for (let h = abre; h <= cierra; h++) lista.push(h);
    return lista;
  }, [sede]);

  const permiteIluminacion = inicio >= 18;

  function cambiarCriterio(fn) {
    fn();
    setCanchas(null);          // el resultado anterior ya no corresponde a lo que se pide
    setElegidas(new Set());
    setOcupadas([]);
    setError("");
  }

  async function buscar() {
    setBuscando(true);
    setError("");
    setOcupadas([]);
    try {
      const data = await apiFetch(
        `/reservas/evento/disponibilidad?sedeId=${id}&fecha=${fecha}` +
        `&horaInicio=${hh(inicio)}:00&horaFin=${hh(fin)}:00&iluminacion=${iluminacion && permiteIluminacion}`
      );
      setCanchas(data);
      setElegidas(new Set());
    } catch (e) {
      setError(e.message);
    } finally {
      setBuscando(false);
    }
  }

  const libres = (canchas || []).filter(c => c.libre);
  const total = (canchas || []).filter(c => elegidas.has(c.canchaId)).reduce((s, c) => s + c.precio, 0);

  function alternar(canchaId) {
    setElegidas(prev => {
      const n = new Set(prev);
      if (n.has(canchaId)) n.delete(canchaId); else n.add(canchaId);
      return n;
    });
  }

  function todasLasLibres() {
    setElegidas(elegidas.size === libres.length ? new Set() : new Set(libres.map(c => c.canchaId)));
  }

  async function reservar() {
    setPagando(true);
    setError("");
    setOcupadas([]);
    try {
      const data = await apiFetch("/pagos/evento/iniciar", {
        method: "POST",
        body: JSON.stringify({
          usuarioId: usuario.id,
          sedeId: Number(id),
          fecha,
          horaInicio: `${hh(inicio)}:00`,
          horaFin: `${hh(fin)}:00`,
          iluminacion: iluminacion && permiteIluminacion,
          canchaIds: [...elegidas],
          metodo,
        }),
      });
      if (data?.initPoint) {
        window.location.href = data.initPoint;   // tarjeta, simulación o checkout de Mercado Pago
      } else {
        setError("No se pudo iniciar el pago.");
      }
    } catch (e) {
      setError(e.message);
      if (e.status === 409) {
        setOcupadas(e.body?.canchasOcupadas || []);
        buscar();                                  // se vuelve a mostrar cómo quedó la disponibilidad
      }
    } finally {
      setPagando(false);
    }
  }

  if (usuario?.rol !== "SOCIO") {
    return (
      <div className="evento-page">
        <NavbarPrivate />
        <main className="evento-main">
          <h1 className="evento-titulo">🎉 Reservar para un evento</h1>
          <p className="evento-aviso">Esta opción es solo para socios. Podés hacerte socio desde tu perfil.</p>
          <button className="evento-btn" onClick={() => navigate("/perfil")}>Ir a mi perfil</button>
        </main>
        <Footer />
      </div>
    );
  }

  const hoy = toFechaISO(0);
  const maxFecha = toFechaISO(DIAS_MAX_SOCIO);

  return (
    <div className="evento-page">
      <NavbarPrivate />
      <main className="evento-main">
        <button className="evento-volver" onClick={() => navigate(`/sedes/${id}`)}>‹ Volver a la sede</button>
        <h1 className="evento-titulo">🎉 Reservar para un evento{sede ? ` en ${sede.nombre}` : ""}</h1>
        <p className="evento-sub">
          Elegí un día y un horario, y reservá varias canchas a la vez (por ejemplo, todas). Se paga una sola vez y
          la reserva es <strong>todo o nada</strong>: si alguna cancha se ocupa antes de pagar, no se reserva ninguna.
        </p>

        <section className="evento-card">
          <div className="evento-fila">
            <label>Día
              <input type="date" value={fecha} min={hoy} max={maxFecha}
                onChange={e => cambiarCriterio(() => setFecha(e.target.value))} />
            </label>
            <label>Desde
              <select value={inicio} onChange={e => cambiarCriterio(() => {
                const h = Number(e.target.value);
                setInicio(h);
                if (fin <= h) setFin(h + 1);
              })}>
                {horas.slice(0, -1).map(h => <option key={h} value={h}>{hh(h)}</option>)}
              </select>
            </label>
            <label>Hasta
              <select value={fin} onChange={e => cambiarCriterio(() => setFin(Number(e.target.value)))}>
                {horas.filter(h => h > inicio).map(h => <option key={h} value={h}>{hh(h)}</option>)}
              </select>
            </label>
            <label className={`evento-check ${permiteIluminacion ? "" : "evento-check--off"}`}>
              <input type="checkbox" checked={iluminacion && permiteIluminacion} disabled={!permiteIluminacion}
                onChange={e => cambiarCriterio(() => setIluminacion(e.target.checked))} />
              Iluminación {permiteIluminacion ? "" : "(desde las 18:00)"}
            </label>
            <button className="evento-btn" onClick={buscar} disabled={buscando || !fecha || !sede}>
              {buscando ? "Buscando..." : "Ver canchas disponibles"}
            </button>
          </div>
        </section>

        {error && <p className="evento-error" role="alert">{error}</p>}
        {ocupadas.length > 0 && (
          <p className="evento-error">
            Ya no están libres: {ocupadas.map(c => c.nombre).join(", ")}. No se reservó ninguna cancha.
          </p>
        )}

        {canchas && (
          <section className="evento-card">
            <div className="evento-cabecera">
              <h2>Canchas ({libres.length} libres de {canchas.length})</h2>
              {libres.length > 0 && (
                <button className="evento-link" onClick={todasLasLibres}>
                  {elegidas.size === libres.length ? "Quitar todas" : "Seleccionar todas las libres"}
                </button>
              )}
            </div>
            {canchas.length === 0 && <p>Esta sede no tiene canchas habilitadas.</p>}
            <ul className="evento-lista">
              {canchas.map(c => (
                <li key={c.canchaId} className={c.libre ? "" : "evento-item--ocupada"}>
                  <label>
                    <input type="checkbox" disabled={!c.libre} checked={elegidas.has(c.canchaId)}
                      onChange={() => alternar(c.canchaId)} />
                    <span className="evento-nombre">{c.nombre} · Fútbol {c.tipo}</span>
                    <span className="evento-estado">{c.libre ? pesos(c.precio) : "Ocupada"}</span>
                  </label>
                </li>
              ))}
            </ul>

            {libres.length > 0 && (
              <div className="evento-pago">
                <label>Método de pago
                  <select value={metodo} onChange={e => setMetodo(e.target.value)}>
                    <option value="TARJETA_CREDITO">Tarjeta de crédito</option>
                    <option value="TARJETA_DEBITO">Tarjeta de débito</option>
                    <option value="MERCADO_PAGO">Mercado Pago</option>
                  </select>
                </label>
                <div className="evento-total">
                  {elegidas.size} {elegidas.size === 1 ? "cancha" : "canchas"} · Total (con tu 10 % de socio):
                  <strong> {pesos(total)}</strong>
                </div>
                <button className="evento-btn evento-btn--primario" onClick={reservar}
                  disabled={pagando || elegidas.size === 0}>
                  {pagando ? "Procesando..." : "Ir a pagar"}
                </button>
              </div>
            )}
          </section>
        )}
      </main>
      <Footer />
    </div>
  );
}

export default ReservaEvento;
