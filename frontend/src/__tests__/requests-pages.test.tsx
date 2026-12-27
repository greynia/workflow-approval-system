import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { server } from "@/mocks/server";
import RequestsPage from "@/app/[locale]/(dashboard)/requests/page";
import { renderWithProviders } from "./test-utils";
import type { LeaveRequestSummary } from "@/types/leave";

jest.mock("@/i18n/navigation", () => ({
  Link: ({ href, children, ...rest }: { href: string; children: React.ReactNode; [k: string]: unknown }) => (
    <a href={href} {...rest}>{children}</a>
  ),
  useRouter: () => ({ replace: jest.fn(), push: jest.fn() }),
}));

function request(id: number): LeaveRequestSummary {
  return {
    id,
    type: "ANNUAL",
    startTime: "2026-01-07T09:00:00",
    endTime: "2026-01-07T18:00:00",
    durationMinutes: 480,
    status: "PENDING",
    currentStage: "WAITING_DEPUTY",
    createdAt: "2026-01-01T00:00:00Z",
  };
}

/** Request ids count down from the total, newest first. */
function serveRequests(total: number) {
  server.use(
    http.get("/api/requests", ({ request: { url } }) => {
      const { searchParams } = new URL(url);
      const page = Number(searchParams.get("page"));
      const size = Number(searchParams.get("size"));
      const ids = Array.from({ length: total }, (_, index) => total - index);
      return HttpResponse.json({
        items: ids.slice(page * size, (page + 1) * size).map(request),
        currentPage: page,
        totalCount: total,
        pageSize: size,
        totalPages: Math.ceil(total / size),
      });
    }),
  );
}

function hasRequest(id: number): boolean {
  return document.querySelector(`a[href="/requests/${id}"]`) !== null;
}

describe("RequestsPage pages", () => {
  it("reaches requests beyond the first ten, and comes back", async () => {
    const user = userEvent.setup();
    serveRequests(12);

    renderWithProviders(<RequestsPage />);

    expect(await screen.findByText("Page 1 of 2 (12 requests)")).toBeInTheDocument();
    expect(hasRequest(3)).toBe(true);
    expect(hasRequest(2)).toBe(false);
    expect(screen.getByRole("button", { name: "Previous" })).toBeDisabled();

    await user.click(screen.getByRole("button", { name: "Next" }));

    expect(await screen.findByText("Page 2 of 2 (12 requests)")).toBeInTheDocument();
    expect(hasRequest(1)).toBe(true);
    expect(hasRequest(3)).toBe(false);
    expect(screen.getByRole("button", { name: "Next" })).toBeDisabled();

    await user.click(screen.getByRole("button", { name: "Previous" }));

    await waitFor(() => expect(hasRequest(12)).toBe(true));
  });

  it("shows no page buttons when everything fits on one page", async () => {
    serveRequests(10);

    renderWithProviders(<RequestsPage />);

    await waitFor(() => expect(hasRequest(1)).toBe(true));
    expect(screen.queryByRole("button", { name: "Next" })).not.toBeInTheDocument();
  });
});
