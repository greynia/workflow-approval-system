import { screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { server } from "@/mocks/server";
import { useAuthStore } from "@/stores/auth-store";
import RequestDetailPage from "@/app/[locale]/(dashboard)/requests/[id]/page";
import { renderWithProviders } from "./test-utils";
import type { LeaveRequestDetail } from "@/types/leave";

jest.mock("next/navigation", () => ({
  useParams: () => ({ id: "42" }),
}));

jest.mock("@/i18n/navigation", () => ({
  Link: ({ href, children, ...rest }: { href: string; children: React.ReactNode; [k: string]: unknown }) => (
    <a href={href} {...rest}>{children}</a>
  ),
  usePathname: () => "/requests/42",
  useRouter: () => ({ replace: jest.fn(), push: jest.fn() }),
}));

function pendingRequest(overrides: Partial<LeaveRequestDetail> = {}): LeaveRequestDetail {
  return {
    id: 42,
    applicantId: 7,
    applicantName: "Alice Chen",
    deputyId: 6,
    deputyName: "Bob Lee",
    type: "ANNUAL",
    startTime: "2999-01-07T09:00:00",
    endTime: "2999-01-07T18:00:00",
    durationMinutes: 480,
    reason: "Family trip",
    status: "PENDING",
    currentStage: "WAITING_DEPUTY",
    createdAt: "2026-01-01T00:00:00Z",
    updatedAt: "2026-01-01T00:00:00Z",
    approvalSteps: [],
    approvalActions: [],
    ...overrides,
  };
}

function serveRequest(detail: LeaveRequestDetail) {
  server.use(http.get("/api/requests/:id", () => HttpResponse.json(detail, { status: 200 })));
}

beforeEach(() => {
  useAuthStore.setState({
    user: { employeeId: 7, name: "Alice Chen", role: "EMPLOYEE", permissions: ["request.view"] },
  });
});

describe("RequestDetailPage cancel button", () => {
  it("cancels the request once the applicant confirms, and shows the new status", async () => {
    const user = userEvent.setup();
    let detail = pendingRequest();
    const cancelled = jest.fn();
    server.use(
      http.get("/api/requests/:id", () => HttpResponse.json(detail, { status: 200 })),
      http.patch("/api/requests/:id/cancel", ({ params }) => {
        cancelled(params.id);
        detail = pendingRequest({ status: "CANCELLED" });
        return new HttpResponse(null, { status: 204 });
      }),
    );

    renderWithProviders(<RequestDetailPage />);
    await user.click(await screen.findByRole("button", { name: "Cancel request" }));
    expect(cancelled).not.toHaveBeenCalled();
    await user.click(screen.getByRole("button", { name: "Yes, cancel it" }));

    expect(await screen.findByText("Cancelled")).toBeInTheDocument();
    expect(cancelled).toHaveBeenCalledTimes(1);
    expect(cancelled).toHaveBeenCalledWith("42");
    expect(screen.queryByRole("button", { name: "Cancel request" })).not.toBeInTheDocument();
  });

  it("keeps the request when the applicant changes their mind", async () => {
    const user = userEvent.setup();
    const cancelled = jest.fn();
    serveRequest(pendingRequest());
    server.use(
      http.patch("/api/requests/:id/cancel", () => {
        cancelled();
        return new HttpResponse(null, { status: 204 });
      }),
    );

    renderWithProviders(<RequestDetailPage />);
    await user.click(await screen.findByRole("button", { name: "Cancel request" }));
    await user.click(screen.getByRole("button", { name: "Keep it" }));

    await waitFor(() => expect(screen.queryByRole("dialog")).not.toBeInTheDocument());
    expect(cancelled).not.toHaveBeenCalled();
  });

  it("shows why the backend refused, and loads the current status", async () => {
    const user = userEvent.setup();
    let detail = pendingRequest();
    server.use(
      http.get("/api/requests/:id", () => HttpResponse.json(detail, { status: 200 })),
      http.patch("/api/requests/:id/cancel", () => {
        // The manager approved it while this page was open.
        detail = pendingRequest({ status: "APPROVED" });
        return HttpResponse.json(
          { code: "BAD_REQUEST", message: "Only pending leave requests can be cancelled", requestId: "r" },
          { status: 400 },
        );
      }),
    );

    renderWithProviders(<RequestDetailPage />);
    await user.click(await screen.findByRole("button", { name: "Cancel request" }));
    await user.click(screen.getByRole("button", { name: "Yes, cancel it" }));

    expect(await screen.findByText("Only pending leave requests can be cancelled")).toBeInTheDocument();
    expect(await screen.findByText("Approved")).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });

  it.each([
    ["the leave has started", { startTime: "2020-01-07T09:00:00" }],
    ["the request is already approved", { status: "APPROVED" as const }],
    ["it is someone else's request", { applicantId: 8 }],
  ])("is hidden when %s", async (_case, overrides) => {
    serveRequest(pendingRequest(overrides));

    renderWithProviders(<RequestDetailPage />);

    expect(await screen.findByText("Family trip")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Cancel request" })).not.toBeInTheDocument();
  });
});
