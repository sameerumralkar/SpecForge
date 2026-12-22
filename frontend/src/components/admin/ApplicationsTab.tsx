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
        A repository can belong to one application: on an endpoint, choosing the application then offers its repositories.
        Error codes are named Application code + Repository + Error code: each API's codes get its application's and its
        repository's error code prefix in front (PAY-SGQR-E1001).
      </Typography>
      <ValueList kind="APPLICATION" title="Application" usedBy="endpoint" values={data.data?.applications ?? []}
        hint="The applications endpoints belong to, e.g. Payments Hub, with an error code prefix such as PAY." prefixes />
      <ValueList kind="REPOSITORY" title="Repository" usedBy="endpoint" values={data.data?.repositories ?? []}
        applications={data.data?.applications ?? []}
        hint="Where endpoint code lives, e.g. payments/card-api (project/repository), with an error code prefix such as SGQR." prefixes />
    </Stack>
  )
}
