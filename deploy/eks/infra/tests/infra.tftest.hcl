# AWS 계정 없이 plan 만 본다 (mock 공급자)
mock_provider "aws" {
  mock_data "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::000000000000:role/ci" }
  }
}

variables {
  account_id = "000000000000"
}

run "cluster_like_the_first_round" {
  command = plan

  assert {
    condition     = aws_eks_cluster.this.name == "orderly" && aws_eks_cluster.this.version == "1.35"
    error_message = "클러스터 이름과 버전"
  }

  assert {
    condition     = aws_eks_cluster.this.upgrade_policy[0].support_type == "STANDARD"
    error_message = "비싼 연장 지원으로 넘어가지 않는다"
  }

  assert {
    condition     = aws_eks_cluster.this.access_config[0].bootstrap_cluster_creator_admin_permissions
    error_message = "만든 사용자가 kubectl 을 쓸 수 있다"
  }

  assert {
    condition = (
      aws_eks_node_group.this.instance_types == tolist(["t3.large"]) &&
      aws_eks_node_group.this.disk_size == 50 &&
      aws_eks_node_group.this.scaling_config[0].desired_size == 2 &&
      aws_eks_node_group.this.scaling_config[0].max_size == 3
    )
    error_message = "노드는 t3.large 2대, 최대 3대"
  }

  assert {
    condition = (
      setunion(keys(aws_eks_addon.before_nodes), [aws_eks_addon.coredns.addon_name, aws_eks_addon.ebs_csi.addon_name]) ==
      toset(["vpc-cni", "kube-proxy", "eks-pod-identity-agent", "coredns", "aws-ebs-csi-driver"])
    )
    error_message = "애드온 5개"
  }

  assert {
    condition = { for k, a in aws_eks_pod_identity_association.this : "${a.namespace}/${a.service_account}" => local.pod_roles[k].role } == {
      "commerce/auth-service"                    = "orderly-ses"
      "commerce/product-service"                 = "orderly-images"
      "commerce/observability-storage"           = "orderly-observability"
      "commerce/external-secrets"                = "orderly-external-secrets"
      "kube-system/aws-load-balancer-controller" = "orderly-lbc"
    }
    error_message = "ServiceAccount 마다 자기 역할"
  }
}

run "nodes_public_alb_private" {
  command = plan

  assert {
    condition     = alltrue([for s in aws_subnet.public : s.map_public_ip_on_launch])
    error_message = "NAT 가 없어 노드는 공인 IP 로 나간다"
  }

  assert {
    condition = alltrue([for s in aws_subnet.private :
    s.tags["kubernetes.io/role/internal-elb"] == "1" && s.map_public_ip_on_launch != true])
    error_message = "ALB 는 프라이빗 서브넷에 만든다"
  }

  assert {
    condition     = length(distinct(concat(aws_subnet.public[*].cidr_block, aws_subnet.private[*].cidr_block))) == 4
    error_message = "서브넷 대역이 겹치지 않는다"
  }
}

run "rejects_wrong_account_id" {
  command = plan
  variables { account_id = "123" }
  expect_failures = [var.account_id]
}
