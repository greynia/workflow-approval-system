import { screen } from "@testing-library/react";
import { useAuthStore } from "@/stores/auth-store";
import AdminLeaveBalancesLayout from "@/app/[locale]/(dashboard)/admin/leave-balances/layout";
import { renderWithProviders } from "./test-utils";

const replace = jest.fn();

jest.mock("@/i18n/navigation", () => ({
  useRouter: () => ({ replace, push: jest.fn() }),
}));

beforeEach(() => {
  replace.mockClear();
});

describe("AdminLeaveBalancesLayout", () => {
  it("lets in a user holding the backend's leave.balance.manage permission", () => {
    useAuthStore.setState({
      user: { employeeId: 1, name: "Eva Admin", role: "ADMIN", permissions: ["leave.balance.manage"] },
    });

    renderWithProviders(<AdminLeaveBalancesLayout>quota table</AdminLeaveBalancesLayout>);

    expect(screen.getByText("quota table")).toBeInTheDocument();
    expect(replace).not.toHaveBeenCalled();
  });

  it("sends everyone else back to the home page", () => {
    useAuthStore.setState({
      user: { employeeId: 2, name: "Mina Manager", role: "MANAGER", permissions: ["approval.view"] },
    });

    renderWithProviders(<AdminLeaveBalancesLayout>quota table</AdminLeaveBalancesLayout>);

    expect(screen.queryByText("quota table")).not.toBeInTheDocument();
    expect(replace).toHaveBeenCalledWith("/");
  });
});
