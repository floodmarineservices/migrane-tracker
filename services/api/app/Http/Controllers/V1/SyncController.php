<?php

namespace App\Http\Controllers\V1;

use App\Http\Controllers\Controller;
use App\Models\Device;
use App\Services\SyncService;
use Illuminate\Http\Request;
use Illuminate\Support\Str;

class SyncController extends Controller
{
    public function __construct(private SyncService $sync) {}

    private function device(Request $r): Device
    {
        return Device::where('user_id', $r->user()->id)->findOrFail(Str::after($r->user()->currentAccessToken()->name, 'device:'));
    }

    public function push(Request $r)
    {
        $data = $r->validate([
            'device_generation' => 'required|integer',
            'mutations' => 'required|array|max:500',
            'mutations.*.mutation_id' => 'required|uuid',
            'mutations.*.entity_id' => 'required|uuid',
            'mutations.*.operation' => 'required|in:upsert,delete',
            'mutations.*.base_revision' => 'nullable|integer|min:0',
            'mutations.*.type' => 'required|in:'.implode(',', SyncService::TYPES),
            'mutations.*.episode_id' => 'nullable|uuid',
            'mutations.*.occurred_at' => 'nullable|date',
            'mutations.*.saved_at' => 'nullable|date',
            'mutations.*.payload' => 'nullable|array',
        ]);
        $device = $this->device($r);
        if ((int) $data['device_generation'] !== $device->generation) {
            return response()->json(['error' => 'stale_device_generation'], 409);
        }
        $results = $this->sync->push($r->user(), $device->id, $data['mutations']);
        $device->update(['last_sync_at' => now()]);

        return ['results' => $results];
    }

    public function pull(Request $r)
    {
        $limit = min(500, max(1, (int) $r->query('limit', 200)));
        $page = $this->sync->pull($r->user(), $r->query('cursor'), $limit);

        return $page ?? response()->json(['error' => 'cursor_expired', 'action' => 'snapshot_refresh'], 410);
    }
}
