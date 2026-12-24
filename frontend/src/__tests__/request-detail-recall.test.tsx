import { screen } from "@testing-library/react";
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

function approvedRequest(startTime: string, endTime: string): LeaveRequestDetail {
  return {
    id: 42,
    applicantId: 7,
    applicantName: "Alice Chen",
    deputyId: 6,
    deputyName: "Bob Lee",
    type: "ANNUAL",
    startTime,
    endTime,
    durationMinutes: 480,
    reason: "Family trip",
    status: "APPROVED",
    currentStage: "APPROVED",
    createdAt: "2026-01-01T00:00:00Z",
    updatedAt: "2026-01-01T00:00:00Z",
    approvalSteps: [],
    approvalActions: [],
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

describe("RequestDetailPage recall button", () => {
  it("is offered while the approved leave has not ended", async () => {
    serveRequest(approvedRequest("2999-01-07T09:00:00", "2999-01-07T18:00:00"));

    renderWithProviders(<RequestDetailPage />);

    expect(await screen.findByRole("button", { name: "Apply for Recall" })).toBeInTheDocument();
  });

  it("is hidden once the approved leave has ended", async () => {
    serveRequest(approvedRequest("2020-01-07T09:00:00", "2020-01-07T18:00:00"));

    renderWithProviders(<RequestDetailPage />);

    expect(await screen.findByText("Family trip")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Apply for Recall" })).not.toBeInTheDocument();
  });
});
