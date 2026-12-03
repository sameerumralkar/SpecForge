import { Stack, Typography } from '@mui/material'
import { useReferenceData } from '../../api/hooks'
import { ValueList } from './ReferenceDataTab'

/** The applications and repositories endpoints are assigned to (a drop-down each on an endpoint's Definition tab). */
export function ApplicationsTab() {
  const data = useReferenceData()
  return (
    <Stack spacing={3}>
      <Typography color="text.secondary">
        Each endpoint can name the application it belongs to and the repository its code lives in, chosen from these lists.
      </Typography>
      <ValueList kind="APPLICATION" title="Application" usedBy="endpoint" values={data.data?.applications ?? []}
        hint="The applications endpoints belong to, e.g. Payments Hub." />
      <ValueList kind="REPOSITORY" title="Repository" usedBy="endpoint" values={data.data?.repositories ?? []}
        hint="Where endpoint code lives, e.g. payments/card-api (project/repository)." />
    </Stack>
  )
}
