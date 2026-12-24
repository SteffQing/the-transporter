// The one table in the app. This is the ONLY file that imports
// @tanstack/react-table: pages describe columns with the small Column type
// below and get sorting, search, paging, skeleton rows, an empty state and a
// phone layout for free.
import {
  flexRender,
  getCoreRowModel,
  getFilteredRowModel,
  getPaginationRowModel,
  getSortedRowModel,
  useReactTable,
  type ColumnDef,
  type SortingState,
} from "@tanstack/react-table";
import { useMemo, useState, type ReactNode } from "react";
import { useMediaQuery, type List } from "../hooks";

export type Column<T> = {
  key: string;
  header: string;
  /** Raw value, used for sorting and search. */
  value: (row: T) => string | number | boolean | null;
  /** How to show it; defaults to the raw value. */
  cell?: (row: T) => ReactNode;
  align?: "start" | "end";
  sortable?: boolean;
  /**
   * Phone layout: each row becomes a stacked item.
   * "title" is the bold first line, "detail" joins the line under it,
   * "aside" sits on the right (amounts, status), "hide" drops it.
   * Defaults to "detail".
   */
  phone?: "title" | "detail" | "aside" | "hide";
};

export type TableProps<T> = {
  rows?: T[] | null;
  /**
   * A list too long to load at once (useList), instead of rows and loading. The
   * server searches and orders it, and a "Load more" button replaces the pages.
   */
  list?: List<T>;
  columns: Column<T>[];
  rowKey: (row: T) => string;
  loading?: boolean;
  /** Shown when there are no rows. Say what to do next. */
  empty: ReactNode;
  /** Adds a search box over the searchable text of every column. */
  searchPlaceholder?: string;
  pageSize?: number;
  initialSort?: { key: string; desc?: boolean };
  /** Buttons for a row (approve, edit...). Rendered last on desktop, under the row on phones. */
  actions?: (row: T) => ReactNode;
  /** The phone layout on every screen, for tables in a Sheet: it is as narrow as a phone. */
  stacked?: boolean;
  /** Accessible name for the table. */
  label: string;
};

const MORE = 50;
// One array for "nothing yet": a new one on every render makes the table reset itself forever.
const NONE: unknown[] = [];

export function Table<T>({
  rows: allRows,
  list,
  columns,
  rowKey,
  loading: rowsLoading,
  empty,
  searchPlaceholder,
  pageSize = 25,
  initialSort,
  actions,
  label,
  stacked,
}: TableProps<T>) {
  const phone = useMediaQuery("(max-width: 720px)") || !!stacked;
  const [sorting, setSorting] = useState<SortingState>(initialSort ? [{ id: initialSort.key, desc: !!initialSort.desc }] : []);
  const [localSearch, setLocalSearch] = useState("");
  const [shown, setShown] = useState(pageSize); // lists only
  const [search, setSearch] = list ? [list.q, list.setQ] : [localSearch, setLocalSearch];
  const loading = list ? list.loading : rowsLoading;
  const rows = useMemo(() => (list ? list.rows?.slice(0, shown) : allRows), [list?.rows, shown, allRows]);
  const hasMore = !!list?.rows && (list.rows.length > shown || list.more);

  function more() {
    if (!list?.rows) return;
    if (list.more && list.rows.length < shown + MORE) list.loadMore();
    setShown(shown + MORE);
  }

  const defs = useMemo<ColumnDef<T>[]>(
    () =>
      columns.map((c) => ({
        id: c.key,
        header: c.header,
        accessorFn: c.value,
        enableSorting: !!c.sortable && !list, // sorting half a list would mislead
        cell: (ctx) => (c.cell ? c.cell(ctx.row.original) : String(ctx.getValue() ?? "")),
      })),
    [columns, !list],
  );

  const table = useReactTable({
    data: (rows ?? NONE) as T[],
    columns: defs,
    state: { sorting, globalFilter: list ? "" : search },
    onSortingChange: setSorting,
    onGlobalFilterChange: setSearch,
    globalFilterFn: "includesString",
    getRowId: rowKey,
    getCoreRowModel: getCoreRowModel(),
    getSortedRowModel: getSortedRowModel(),
    getFilteredRowModel: getFilteredRowModel(),
    getPaginationRowModel: getPaginationRowModel(),
    initialState: { pagination: { pageSize: list ? Number.MAX_SAFE_INTEGER : pageSize } },
  });

  const meta = (id: string) => columns.find((c) => c.key === id)!;
  const pageRows = table.getRowModel().rows;
  const showSkeleton = loading && !rows;
  const pages = table.getPageCount();
  // A column of buttons only when some row on screen has one.
  const rowActions = actions && pageRows.some((r) => actions(r.original) != null) ? actions : undefined;

  return (
    <div className="table" aria-busy={loading || undefined}>
      {searchPlaceholder && (
        <input
          className="table-search"
          type="search"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder={searchPlaceholder}
          aria-label={searchPlaceholder}
        />
      )}

      {showSkeleton ? (
        <SkeletonRows count={phone ? 4 : 6} />
      ) : pageRows.length === 0 ? (
        <div className="table-empty">{list && loading ? "Looking..." : search ? `Nothing matches "${search}".` : empty}</div>
      ) : phone ? (
        <ul className="table-list" aria-label={label}>
          {pageRows.map((row) => {
            const cells = row.getVisibleCells();
            const pick = (kind: Column<T>["phone"]) => cells.filter((c) => (meta(c.column.id).phone ?? "detail") === kind);
            return (
              <li key={row.id} className="table-item">
                <div className="table-item-main">
                  <div className="table-item-title">
                    {pick("title").map((c) => (
                      <span key={c.id}>{flexRender(c.column.columnDef.cell, c.getContext())}</span>
                    ))}
                  </div>
                  <div className="table-item-detail">
                    {pick("detail").map((c) => (
                      <span key={c.id}>{flexRender(c.column.columnDef.cell, c.getContext())}</span>
                    ))}
                  </div>
                </div>
                <div className="table-item-aside">
                  {pick("aside").map((c) => (
                    <span key={c.id}>{flexRender(c.column.columnDef.cell, c.getContext())}</span>
                  ))}
                </div>
                {actions?.(row.original) != null && <div className="table-item-actions">{actions(row.original)}</div>}
              </li>
            );
          })}
        </ul>
      ) : (
        <div className="table-scroll">
          <table aria-label={label}>
            <thead>
              {table.getHeaderGroups().map((hg) => (
                <tr key={hg.id}>
                  {hg.headers.map((h) => {
                    const c = meta(h.column.id);
                    const sorted = h.column.getIsSorted();
                    return (
                      <th
                        key={h.id}
                        className={c.align === "end" ? "end" : undefined}
                        aria-sort={sorted === "asc" ? "ascending" : sorted === "desc" ? "descending" : undefined}
                      >
                        {h.column.getCanSort() ? (
                          <button className="th-sort" onClick={h.column.getToggleSortingHandler()}>
                            {c.header}
                            <span className="th-arrow" aria-hidden>
                              {sorted === "asc" ? "▲" : sorted === "desc" ? "▼" : ""}
                            </span>
                          </button>
                        ) : (
                          c.header
                        )}
                      </th>
                    );
                  })}
                  {rowActions && <th aria-label="Actions" />}
                </tr>
              ))}
            </thead>
            <tbody>
              {pageRows.map((row) => (
                <tr key={row.id}>
                  {row.getVisibleCells().map((cell) => (
                    <td key={cell.id} className={meta(cell.column.id).align === "end" ? "end" : undefined}>
                      {flexRender(cell.column.columnDef.cell, cell.getContext())}
                    </td>
                  ))}
                  {rowActions && (
                    <td className="end">
                      <div className="td-actions">{rowActions(row.original)}</div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {hasMore && (
        <button className="secondary table-more" onClick={more} disabled={loading}>
          {loading ? "Loading..." : "Load more"}
        </button>
      )}
      {pages > 1 && (
        <div className="table-pager">
          <button onClick={() => table.previousPage()} disabled={!table.getCanPreviousPage()}>
            Previous
          </button>
          <span>
            Page {table.getState().pagination.pageIndex + 1} of {pages}
          </span>
          <button onClick={() => table.nextPage()} disabled={!table.getCanNextPage()}>
            Next
          </button>
        </div>
      )}
    </div>
  );
}

function SkeletonRows({ count }: { count: number }) {
  return (
    <div className="table-skeleton" aria-busy="true" aria-label="Loading">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="skeleton-row">
          <span className="skeleton" style={{ width: `${40 + ((i * 17) % 35)}%` }} />
          <span className="skeleton" style={{ width: "18%" }} />
        </div>
      ))}
    </div>
  );
}
