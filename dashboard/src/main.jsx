import { createRoot } from "react-dom/client";

import App from "./App";
import { startTheme } from "./theme/theme";
import "./styles.css";

startTheme();

createRoot(document.getElementById("root")).render(<App />);
