// Pickup and drop-off points. Riders can only travel between these, so this
// list is the map of the service.
import { useState, type FormEvent } from "react";
import { api, type Point } from "../api";
import { Table, type Column } from "../components/Table";
import { ErrorNote, PageHead, Sheet, Status } from "../components/ui";
import { useApi } from "../hooks";

const blank: Omit<Point, "id"> = { name: "", area: "", city: "Lokoja", lat: 0, lng: 0, active: true };

export function Places() {
  const points = useApi<{ points: Point[] }>("/v1/admin/pickup-points");
  const [editing, setEditing] = useState<Point | Omit<Point, "id"> | null>(null);

  const columns: Column<Point>[] = [
    { key: "name", header: "Point", value: (p) => p.name, phone: "title", sortable: true },
    { key: "area", header: "Area", value: (p) => p.area, sortable: true },
    { key: "city", header: "City", value: (p) => p.city, sortable: true },
    {
      key: "where",
      header: "Location",
      value: (p) => `${p.lat.toFixed(4)}, ${p.lng.toFixed(4)}`,
      cell: (p) => (
        <a href={`https://www.openstreetmap.org/?mlat=${p.lat}&mlon=${p.lng}#map=17/${p.lat}/${p.lng}`} target="_blank" rel="noreferrer">
          View on map
        </a>
      ),
      phone: "hide",
    },
    {
      key: "active",
      header: "Status",
      value: (p) => (p.active ? "In use" : "Paused"),
      cell: (p) => <Status tone={p.active ? "good" : "plain"}>{p.active ? "In use" : "Paused"}</Status>,
      phone: "aside",
    },
  ];

  return (
    <>
      <PageHead title="Places">
        <button onClick={() => setEditing(blank)}>Add point</button>
      </PageHead>
      <ErrorNote message={points.error} onRetry={points.reload} />
      <Table
        label="Pickup points"
        rows={points.data?.points}
        loading={points.loading}
        columns={columns}
        rowKey={(p) => String(p.id)}
        searchPlaceholder="Search points"
        actions={(p) => (
          <button className="ghost" onClick={() => setEditing(p)}>
            Edit
          </button>
        )}
        empty="No points yet. Add the busy places riders already gather at."
      />
      <p className="muted small">
        Fares use road distances between points. Until those are loaded, the app estimates from straight-line distance.
      </p>

      <Sheet open={editing !== null} title={editing && "id" in editing ? "Edit point" : "Add point"} onClose={() => setEditing(null)}>
        {editing && (
          <PointForm
            initial={editing}
            onSaved={() => {
              setEditing(null);
              points.reload();
            }}
          />
        )}
      </Sheet>
    </>
  );
}

function PointForm({ initial, onSaved }: { initial: Point | Omit<Point, "id">; onSaved: () => void }) {
  const [p, setP] = useState(initial);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const set = <K extends keyof Point>(k: K, v: Point[K]) => setP((old) => ({ ...old, [k]: v }));

  async function submit(e: FormEvent) {
    e.preventDefault();
    setSaving(true);
    setError(null);
    const { id, ...body } = p as Point;
    try {
      await api(id ? `/v1/admin/pickup-points/${id}` : "/v1/admin/pickup-points", { method: id ? "PUT" : "POST", body });
      onSaved();
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't save.");
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="form" onSubmit={submit}>
      <label>
        Name
        <input required value={p.name} onChange={(e) => set("name", e.target.value)} placeholder="Ganaja Junction" />
      </label>
      <label>
        Area
        <input value={p.area} onChange={(e) => set("area", e.target.value)} placeholder="Ganaja" />
      </label>
      <label>
        City
        <input required value={p.city} onChange={(e) => set("city", e.target.value)} />
      </label>
      <div className="form-row">
        <label>
          Latitude
          <input required inputMode="decimal" value={p.lat || ""} onChange={(e) => set("lat", Number(e.target.value))} />
        </label>
        <label>
          Longitude
          <input required inputMode="decimal" value={p.lng || ""} onChange={(e) => set("lng", Number(e.target.value))} />
        </label>
      </div>
      <p className="muted small">Standing at the spot? Long-press it in any maps app to copy the coordinates.</p>
      <label className="check">
        <input type="checkbox" checked={p.active} onChange={(e) => set("active", e.target.checked)} />
        Riders can pick this point
      </label>
      <ErrorNote message={error} />
      <button type="submit" disabled={saving}>
        {saving ? "Saving..." : "Save point"}
      </button>
    </form>
  );
}
