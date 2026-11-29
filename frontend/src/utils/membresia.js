import { apiFetch } from "./api";

/**
 * Consulta el estado real de la membresía del usuario logueado (VIGENTE, VENCIDA o SIN_MEMBRESIA) y deja el rol
 * de la sesión de acuerdo con el servidor: si la membresía venció, el usuario pasa a NO_SOCIO.
 * Devuelve { membresia, usuario } o null si no se pudo consultar.
 */
export async function sincronizarMembresia() {
  try {
    const usuario = JSON.parse(sessionStorage.getItem("usuario"));
    if (!usuario?.id) return null;
    const membresia = await apiFetch(`/usuarios/${usuario.id}/membresia`);
    let actualizado = usuario;
    if (membresia.rol && membresia.rol !== usuario.rol) {
      actualizado = { ...usuario, rol: membresia.rol };
      sessionStorage.setItem("usuario", JSON.stringify(actualizado));
    }
    return { membresia, usuario: actualizado };
  } catch {
    return null;
  }
}
