import { screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { server } from "@/mocks/server";
import RecallsPage from "@/app/[locale]/(dashboard)/recalls/page";
import { renderWithProviders } from "./test-utils";
import type { PendingRecall } from "@/types/recall";

jest.mock("@/i18n/navigation", () => ({
  Link: ({ href, children, ...rest }: { href: string; children: React.ReactNode; [k: string]: unknown }) => (
    <a href={href} {...rest}>{children}</a>
  ),
  usePathname: () => "/recalls",
  useRouter: () => ({ replace: jest.fn(), push: jest.fn() }),
}));

const partlyTakenLeave: PendingRecall = {
  stepId: 9001,
  requestId: 1001,
  applicantId: 3,
  applicantName: "Alice Chen",
  leaveType: "ANNUAL",
  durationMinutes: 2400,
  refundMinutes: 960,
  startTime: "2026-12-21T09:00:00",
  endTime: "2026-12-25T18:00:00",
  recallReason: "Needed back at work",
};

describe("RecallsPage", () => {
  it("tells the manager how much quota an approval gives back", async () => {
    server.use(http.get("/api/recalls/pending", () => HttpResponse.json([partlyTakenLeave], { status: 200 })));
    const user = userEvent.setup();
    renderWithProviders(<RecallsPage />);

    await user.click((await screen.findAllByRole("button", { name: "Approve Recall" }))[0]);

    expect(within(await screen.findByRole("dialog")).getByText("16h will be refunded")).toBeInTheDocument();
  });

  it("cuts a long reason short, so the buttons stay in the table", async () => {
    const recallReason = "客戶臨時要求提前上線需要回公司處理".repeat(10);
    server.use(
      http.get("/api/recalls/pending", () => HttpResponse.json([{ ...partlyTakenLeave, recallReason }], { status: 200 })),
    );
    renderWithProviders(<RecallsPage />);

    // truncate has no effect on an inline element; the full text stays available as a tooltip.
    expect(await screen.findByTitle(recallReason)).toHaveClass("block", "truncate");
  });
});
