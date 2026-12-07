import React from 'react'
import ReactDOM from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import { AuthProvider } from './contexts/AuthContext'
import { AppearanceProvider } from './contexts/AppearanceContext'
import { RealtimeProvider } from './contexts/RealtimeContext'
import App from './App.jsx'
import './index.css'

ReactDOM.createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <BrowserRouter>
      {/* AuthProvider must sit inside BrowserRouter so child components
          (including PrivateRoute and LoginPage) can use both useAuth and
          React Router hooks in the same render. */}
      <AuthProvider>
        <AppearanceProvider>
          <RealtimeProvider>
            <App />
          </RealtimeProvider>
        </AppearanceProvider>
      </AuthProvider>
    </BrowserRouter>
  </React.StrictMode>,
)
