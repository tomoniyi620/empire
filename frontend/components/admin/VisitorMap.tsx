'use client'
import { MapContainer, TileLayer, CircleMarker, Popup } from 'react-leaflet'
import type { MapPoint } from '@/lib/types'
import 'leaflet/dist/leaflet.css'

interface VisitorMapProps {
  points: MapPoint[]
}

const MAX_RADIUS = 30
const MIN_RADIUS = 5

export default function VisitorMap({ points }: Readonly<VisitorMapProps>) {
  const maxVisits = Math.max(...points.map((p) => p.visits), 1)

  return (
    <div className="relative h-full w-full">
      <MapContainer
        center={[20, 0]}
        zoom={2}
        style={{ height: '100%', width: '100%' }}
        scrollWheelZoom={false}
        className="rounded"
      >
        <TileLayer
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>'
          url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        />
        {points.map((point) => {
          const radius = MIN_RADIUS + ((point.visits / maxVisits) * (MAX_RADIUS - MIN_RADIUS))
          return (
            <CircleMarker
              key={`${point.lat},${point.lng}`}
              center={[point.lat, point.lng]}
              radius={radius}
              pathOptions={{
                color: '#C9A84C',
                fillColor: '#C9A84C',
                fillOpacity: 0.5,
                weight: 1,
              }}
            >
              <Popup>
                <div className="text-sm">
                  <div className="font-semibold">{point.city || 'Unknown city'}</div>
                  <div className="text-gray-600">{point.country}</div>
                  <div className="font-bold mt-1" style={{ color: '#C9A84C' }}>
                    {point.visits.toLocaleString()} visits
                  </div>
                </div>
              </Popup>
            </CircleMarker>
          )
        })}
      </MapContainer>

      {points.length === 0 && (
        <div className="absolute inset-0 flex items-center justify-center pointer-events-none z-[1000]">
          <div className="bg-white/90 backdrop-blur-sm rounded-lg px-5 py-3 text-center shadow">
            <p className="text-sm font-medium text-gray-700">No location data yet</p>
            <p className="text-xs text-gray-500 mt-0.5">Visitor dots will appear as people browse the site</p>
          </div>
        </div>
      )}
    </div>
  )
}
