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
import { useMediaQuery } from "../hooks";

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
  rows: T[] | null | undefined;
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
  /** Accessible name for the table. */
  label: string;
};

export function Table<T>({
  rows,
  columns,
  rowKey,
  loading,
  empty,
  searchPlaceholder,
  pageSize = 25,
  initialSort,
  actions,
  label,
}: TableProps<T>) {
  const phone = useMediaQuery("(max-width: 720px)");
  const [sorting, setSorting] = useState<SortingState>(initialSort ? [{ id: initialSort.key, desc: !!initialSort.desc }] : []);
  const [search, setSearch] = useState("");

  const defs = useMemo<ColumnDef<T>[]>(
    () =>
      columns.map((c) => ({
        id: c.key,
        header: c.header,
        accessorFn: c.value,
        enableSorting: !!c.sortable,
        cell: (ctx) => (c.cell ? c.cell(ctx.row.original) : String(ctx.getValue() ?? "")),
      })),
    [columns],
  );

  const table = useReactTable({
    data: rows ?? [],
    columns: defs,
    state: { sorting, globalFilter: search },
    onSortingChange: setSorting,
    onGlobalFilterChange: setSearch,
    globalFilterFn: "includesString",
    getRowId: rowKey,
    getCoreRowModel: getCoreRowModel(),
    getSortedRowModel: getSortedRowModel(),
    getFilteredRowModel: getFilteredRowModel(),
    getPaginationRowModel: getPaginationRowModel(),
    initialState: { pagination: { pageSize } },
  });

  const meta = (id: string) => columns.find((c) => c.key === id)!;
  const pageRows = table.getRowModel().rows;
  const showSkeleton = loading && !rows;
  const pages = table.getPageCount();

  return (
    <div className="table">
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
        <div className="table-empty">{search ? `Nothing matches "${search}".` : empty}</div>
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
                {actions && <div className="table-item-actions">{actions(row.original)}</div>}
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
                  {actions && <th aria-label="Actions" />}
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
                  {actions && (
                    <td className="end">
                      <div className="td-actions">{actions(row.original)}</div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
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
