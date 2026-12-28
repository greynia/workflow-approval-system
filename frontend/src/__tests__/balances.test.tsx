import { fireEvent, screen } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { server } from "@/mocks/server";
import LeaveBalancesPage from "@/app/[locale]/(dashboard)/balances/page";
import { renderWithProviders } from "./test-utils";

describe("LeaveBalancesPage", () => {
  it("shows this year first and can switch to next year", async () => {
    const thisYear = new Date().getFullYear();
    server.use(
      http.get("/api/requests/balance", ({ request }) => {
        const year = Number(new URL(request.url).searchParams.get("year"));
        const usedMinutes = year === thisYear ? 14400 : 0;
        return HttpResponse.json([
          { leaveType: "SICK", quotaMinutes: 14400, usedMinutes, remainingMinutes: 14400 - usedMinutes },
        ]);
      }),
    );

    renderWithProviders(<LeaveBalancesPage />);
    const year = screen.getByLabelText("Year");
    expect(year).toHaveValue(String(thisYear));
    expect(await screen.findByText("100%")).toBeInTheDocument();

    fireEvent.change(year, { target: { value: String(thisYear + 1) } });

    expect(await screen.findByText("0%")).toBeInTheDocument();
  });
});
