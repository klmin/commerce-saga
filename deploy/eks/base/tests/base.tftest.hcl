# AWS 계정 없이 plan 만 본다 (mock 공급자)
mock_provider "aws" {
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{}" }
  }
}

variables {
  account_id = "000000000000"
}

run "private_bucket_and_read_only_secrets" {
  command = plan

  variables { bucket = "other-name" }

  assert {
    condition     = aws_s3_bucket.data.bucket == "other-name"
    error_message = "버킷 이름을 바꿀 수 있다"
  }

  assert {
    condition = alltrue([
      aws_s3_bucket_public_access_block.data.block_public_acls,
      aws_s3_bucket_public_access_block.data.block_public_policy,
      aws_s3_bucket_public_access_block.data.ignore_public_acls,
      aws_s3_bucket_public_access_block.data.restrict_public_buckets,
    ])
    error_message = "버킷은 비공개다"
  }

  assert {
    condition = (
      data.aws_iam_policy_document.secrets.statement[0].actions == toset(["ssm:GetParameter"]) &&
      data.aws_iam_policy_document.secrets.statement[0].resources == toset(["arn:aws:ssm:ap-northeast-2:000000000000:parameter/orderly/eks/*"])
    )
    error_message = "비밀값 역할은 /orderly/eks/ 읽기만 한다"
  }
}

run "rejects_wrong_account_id" {
  command = plan
  variables { account_id = "123" }
  expect_failures = [var.account_id]
}
